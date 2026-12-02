---
# Allowed version bumps: patch, minor, major
karaf-cellar: patch
---

Fixed clustered installs so a node logs a warning when it removes a bundle from the cluster because the bundle is not installed on that node, and when it uninstalls a local bundle because the cluster has no entry for it. Before, the first case wrote no log at all and the second wrote only a debug line, so a module that disappeared from a cluster left no trace.
