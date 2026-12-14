package ai.mindconnect.agent.starter.postgres.pg;

import java.util.List;

import javax.sql.DataSource;

import org.springframework.core.env.Environment;

import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.jdbc.Sql;

/**
 * Under Postgres persistence, the database every store works on, around the runtime's mapper, and the
 * runtime's pool for the application's beans that work on the database themselves, unless the application
 * defines its own {@link DataSource}, which the runtime then works on. The runtime closes its pool. Imported
 * by {@code PostgresPersistenceConfig}, which applies only there.
 */
public final class PostgresExports extends RegistryExportRegistrar {

    @Override
    protected List<RegistryExport> exports(Environment environment) {
        return List.of(RegistryExport.of("mindconnectSql", Sql.class),
                RegistryExport.of("mindconnectDataSource", DataSource.class).unlessPresent().closedBy(""));
    }
}
