package ai.mindconnect.agent.starter.postgres.pg;

import java.util.List;

import org.springframework.core.env.Environment;

import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.jdbc.Sql;

/** Under Postgres persistence, the database every store works on, around the runtime's mapper. */
public final class PostgresExports extends RegistryExportRegistrar {

    @Override
    protected List<RegistryExport> exports(Environment environment) {
        return "postgres".equals(environment.getProperty("mindconnect.persistence.kind",
                environment.getProperty("mindconnect.persistence", "file")))
                ? List.of(RegistryExport.of("mindconnectSql", Sql.class))
                : List.of();
    }
}
