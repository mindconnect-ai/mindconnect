-- Leased locks between nodes (SharedLockStore): one row per lock ever taken; an expired row is a free lock.
CREATE TABLE IF NOT EXISTS mc_shared_lock (
    id         TEXT        NOT NULL,
    key        TEXT        NOT NULL,
    token      TEXT        NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (id, key)
);
