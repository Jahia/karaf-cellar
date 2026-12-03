---
# Allowed version bumps: patch, minor, major
karaf-cellar: patch
---

Fixed clustered installs so the bundle synchronization of a node logs a warning each time the synchronization takes a bundle away. A node logs a warning when it removes a bundle from the cluster because the bundle is not installed on that node. A node also logs a warning when it uninstalls a local bundle because the cluster has no entry for that bundle.
