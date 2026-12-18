# mc-shared-lock-file

`FileSharedLockStore`: the [`SharedLockStore`](../mc-shared-lock/README.md) on
a directory. One small file per held lock (token and end of lease, replaced
atomically), every change a read-modify-write under an operating-system lock
on the directory's `.guard` file — so any number of processes, and store
instances within one process, may open the same directory.

```java
SharedLockStore locks = new FileSharedLockStore(Path.of("/var/lib/app/locks"), Clock.systemUTC());
```

Guarantees: on one machine with a local file system, at most one holder per
lock at a time. Limits: leases are judged by the clock of whichever process
asks, so machines sharing a directory must agree on the time to well within a
lease; on a network file system the guard is only as good as the server's lock
support (NFSv4 locks; many SMB and older NFS setups do not). Across nodes, use
`mc-shared-lock-pg`.
