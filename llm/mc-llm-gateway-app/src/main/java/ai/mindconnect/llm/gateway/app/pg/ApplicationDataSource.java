package ai.mindconnect.llm.gateway.app.pg;

import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;

import javax.sql.DataSource;

/**
 * The application's data source as the data source of every name the stores ask for; asked only
 * when the Postgres store is chosen, so a run in memory or on files needs no database.
 */
public final class ApplicationDataSource {

    private ApplicationDataSource() {
    }

    public static void provide(PluginRegistry registry, ObjectProvider<DataSource> dataSource) {
        DataSourceService dataSourceService = name -> dataSource.getObject();
        registry.provide(DataSourceService.class, () -> dataSourceService);
    }
}
