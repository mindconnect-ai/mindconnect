# mc-shared-lock

Mutual exclusion between processes and nodes that do not share memory: one
writer per output directory, one caller of an API that tolerates only one, a
job that must not run twice. Plain Java, no dependencies.

```xml
<dependency>
    <groupId>ai.mindconnect</groupId>
    <artifactId>mc-shared-lock</artifactId>
</dependency>
```

## The contract

| Method | Answer |
|--------|--------|
| `acquire(id, key, lease)` | a token, or empty when someone else holds the lock — never waits |
| `renew(id, key, token, lease)` | false when the lease ran out or someone else took over: stop working |
| `release(id, key, token)` | false when the token is not the current holder's — their lock stays untouched |
| `heldUntil(id, key)` | when the current lease ends, empty when free — for an ops view |

A lock is the pair `id` (an owner: a job, a crawl, a tenant) and `key` (the
resource). It is held only for a lease, so a holder that dies lets go; the
token keeps a holder whose lease expired from releasing or renewing the lock
a second holder now owns. The token does not stop that late holder from still
writing to the protected resource — renew before the lease ends, and stop
when `renew` says false.

```java
Optional<String> token = locks.acquire("crawl-1", "out-dir", Duration.ofSeconds(30));
if (token.isPresent()) {
    try {
        // … work, renewing before the lease runs out
    } finally {
        locks.release("crawl-1", "out-dir", token.get());
    }
}
```

## Implementations

| Module | Store | Excludes between |
|--------|-------|------------------|
| `mc-shared-lock` | `InMemorySharedLockStore(clock)` | threads of one process |
| `mc-shared-lock-file` | `FileSharedLockStore(dir, clock)` | processes on one machine (OS file lock on the directory) |
| `mc-shared-lock-pg` | `PgSharedLockStore(dataSource).initSchema()` | nodes sharing a Postgres (database clock) |

Every store passes `SharedLockStoreContract`, shipped in this module's test
jar: expiry, take-over, stale tokens, and threads racing for one key.
