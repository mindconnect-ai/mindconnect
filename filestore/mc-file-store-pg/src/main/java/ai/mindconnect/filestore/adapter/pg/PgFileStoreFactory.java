package ai.mindconnect.filestore.adapter.pg;

import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.port.out.FileStoreFactory;
import ai.mindconnect.jdbc.Sql;

/** The file store as Postgres tables in the namespace the scope names per call, created with its schema. */
public class PgFileStoreFactory implements FileStoreFactory {

    private final Sql sql;
    private final TenantScope scope;

    public PgFileStoreFactory(Sql sql, TenantScope scope) {
        this.sql = sql;
        this.scope = scope;
    }

    @Override
    public FileStore fileStore() {
        return new PgFileStore(sql, scope).initSchema();
    }
}
