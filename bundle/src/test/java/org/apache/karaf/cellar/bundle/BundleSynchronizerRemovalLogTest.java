package org.apache.karaf.cellar.bundle;

import org.apache.karaf.cellar.core.ClusterManager;
import org.apache.karaf.cellar.core.Configurations;
import org.apache.karaf.cellar.core.Group;
import org.apache.karaf.cellar.core.control.Switch;
import org.apache.karaf.cellar.core.control.SwitchStatus;
import org.apache.karaf.cellar.core.event.EventProducer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.expectLastCall;
import static org.easymock.EasyMock.isNull;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Covers the two actions of the synchronizer that take a bundle away: push() removes from the cluster map an entry
 * whose bundle is not installed on the node, and pull() uninstalls a local bundle that has no entry in the map. Each
 * action must leave a WARN line, because one node can erase a module from the whole cluster through them.
 */
public class BundleSynchronizerRemovalLogTest {

    private static final String GROUP = "default";
    private static final String ID = "mod-x/1.0.0";
    private static final String LOCATION = "dx:org.jahia.modules/mod-x/1.0.0";

    private final List<LogRecord> records = new ArrayList<>();
    private final Handler capture = new Handler() {
        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };
    private final Logger julLogger = Logger.getLogger(BundleSynchronizer.class.getName());
    private Level previousLevel;

    private Map<String, BundleState> clusterBundles;
    private TestSynchronizer synchronizer;

    @Before
    public void setUp() throws Exception {
        previousLevel = julLogger.getLevel();
        julLogger.setLevel(Level.ALL);
        julLogger.addHandler(capture);

        clusterBundles = new ConcurrentHashMap<>();
        ClusterManager clusterManager = createNiceMock(ClusterManager.class);
        expect(clusterManager.getMap(Constants.BUNDLE_MAP + Configurations.SEPARATOR + GROUP)).andStubReturn(clusterBundles);
        replay(clusterManager);

        synchronizer = new TestSynchronizer();
        synchronizer.setClusterManager(clusterManager);
        synchronizer.setConfigurationAdmin(configurationAdmin());
        synchronizer.setEventProducer(eventProducer(SwitchStatus.ON));
    }

    @After
    public void tearDown() {
        julLogger.removeHandler(capture);
        julLogger.setLevel(previousLevel);
    }

    @Test
    public void GIVEN_an_entry_whose_bundle_is_not_installed_WHEN_pushing_THEN_the_entry_is_removed_with_a_warning() {
        BundleState state = new BundleState();
        state.setLocation(LOCATION);
        clusterBundles.put(ID, state);
        synchronizer.ownBundleContext = bundleContext();

        synchronizer.push(new Group(GROUP));

        assertFalse("push() kept an entry whose bundle is not installed on the node", clusterBundles.containsKey(ID));
        String warning = singleWarning();
        assertTrue(warning, warning.contains(ID));
        assertTrue(warning, warning.contains(LOCATION));
        assertTrue(warning, warning.contains("cluster group " + GROUP));
    }

    @Test
    public void GIVEN_a_local_bundle_with_no_entry_WHEN_pulling_THEN_the_bundle_is_uninstalled_with_a_warning() throws Exception {
        BundleState library = new BundleState();
        library.setLocation("mvn:org.example/library/2.0.0");
        clusterBundles.put("library/2.0.0", library);
        Bundle bundle = createNiceMock(Bundle.class);
        Hashtable<String, String> headers = new Hashtable<>();
        headers.put(org.osgi.framework.Constants.BUNDLE_VERSION, "1.0.0");
        expect(bundle.getSymbolicName()).andStubReturn("mod-x");
        expect(bundle.getHeaders()).andStubReturn(headers);
        expect(bundle.getLocation()).andStubReturn(LOCATION);
        bundle.uninstall();
        expectLastCall().once();
        replay(bundle);
        synchronizer.setBundleContext(bundleContext(bundle));

        synchronizer.pull(new Group(GROUP));

        verify(bundle);
        String warning = singleWarning();
        assertTrue(warning, warning.contains(ID));
        assertTrue(warning, warning.contains(LOCATION));
        assertTrue(warning, warning.contains("cluster group " + GROUP));
        assertTrue(warning, warning.contains("(cluster map size 1)"));
    }

    private String singleWarning() {
        List<String> warnings = new ArrayList<>();
        for (LogRecord record : records) {
            if (record.getLevel().equals(Level.WARNING)) {
                warnings.add(record.getMessage());
            }
        }
        assertEquals("expected one WARN line, got " + warnings, 1, warnings.size());
        return warnings.get(0);
    }

    private static BundleContext bundleContext(Bundle... bundles) {
        BundleContext context = createNiceMock(BundleContext.class);
        expect(context.getBundles()).andStubReturn(bundles);
        replay(context);
        return context;
    }

    private static ConfigurationAdmin configurationAdmin() throws Exception {
        Hashtable<String, Object> groups = new Hashtable<>();
        groups.put("default.bundle.whitelist.inbound", "*");
        groups.put("default.bundle.whitelist.outbound", "*");
        groups.put("default.bundle.blacklist.inbound", "^(?!dx:)*");
        groups.put("default.bundle.blacklist.outbound", "^(?!dx:)*");

        ConfigurationAdmin configurationAdmin = createMock(ConfigurationAdmin.class);
        expect(configurationAdmin.getConfiguration(Configurations.GROUP, null)).andStubReturn(configuration(groups));
        expect(configurationAdmin.getConfiguration(Configurations.NODE, null)).andStubReturn(configuration(new Hashtable<String, Object>()));
        expect(configurationAdmin.getConfiguration(anyObject(String.class), isNull(String.class))).andStubReturn(configuration(null));
        replay(configurationAdmin);
        return configurationAdmin;
    }

    private static Configuration configuration(Hashtable<String, Object> properties) {
        Configuration configuration = createNiceMock(Configuration.class);
        expect(configuration.getProperties()).andStubReturn(properties);
        replay(configuration);
        return configuration;
    }

    private static EventProducer eventProducer(SwitchStatus status) {
        Switch eventSwitch = createNiceMock(Switch.class);
        expect(eventSwitch.getStatus()).andStubReturn(status);
        replay(eventSwitch);
        EventProducer producer = createNiceMock(EventProducer.class);
        expect(producer.getSwitch()).andStubReturn(eventSwitch);
        replay(producer);
        return producer;
    }

    /**
     * Supplies the bundle context of push() and the synchronizer map, which the OSGi runtime and Hazelcast supply in
     * production. The map holds the marker of the group, so pull() runs its clean-up as on a node that joins a running
     * cluster.
     */
    private static class TestSynchronizer extends BundleSynchronizer {

        private BundleContext ownBundleContext;
        private final Map<String, Boolean> synchronizerMap = new HashMap<>();

        TestSynchronizer() {
            synchronizerMap.put(Constants.BUNDLE_MAP + Configurations.SEPARATOR + GROUP, true);
        }

        @Override
        protected BundleContext getOwnBundleContext() {
            return ownBundleContext;
        }

        @Override
        protected Map<String, Boolean> getSynchronizerMap() {
            return synchronizerMap;
        }
    }
}
