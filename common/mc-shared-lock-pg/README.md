# mc-shared-lock-pg

`PgSharedLockStore`: the [`SharedLockStore`](../mc-shared-lock/README.md) on
Postgres, for nodes that share a database. Plain JDBC through `mc-jdbc`; the
application brings the PostgreSQL driver.

```java
SharedLockStore locks = new PgSharedLockStore(dataSource).initSchema();
```

One row per lock in `mc_shared_lock` (DDL: `ai/mindconnect/sharedlock/pg/schema-shared-lock-postgres.sql`),
every call one statement that compares and sets: acquire is
`INSERT … ON CONFLICT (id, key) DO UPDATE … WHERE expires_at <= clock_timestamp()`,
renew and release only touch the row that still carries the caller's token.
Leases are judged by the database clock, so the nodes need not agree on the time.

The tests run against `jdbc:postgresql://localhost:5433/postgres` (override with
`MC_JDBC_TEST_URL`, `MC_JDBC_TEST_USER`, `MC_JDBC_TEST_PASSWORD`) and skip
themselves when no database answers.
