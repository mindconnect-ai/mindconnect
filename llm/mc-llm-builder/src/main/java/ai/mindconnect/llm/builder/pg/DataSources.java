package ai.mindconnect.llm.builder.pg;

import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.PluginRegistry;

import javax.sql.DataSource;

/**
 * The one data source a program gave, as the data source of every name the stores ask for; in a
 * {@code pg} package because only such a package works with JDBC, and a class of its own so that the
 * builder touches {@code mc-jdbc-plugin} only when a data source was given.
 */
public final class DataSources {

    private DataSources() {
    }

    public static void provide(PluginRegistry registry, DataSource dataSource) {
        DataSourceService dataSourceService = name -> dataSource;
        registry.provide(DataSourceService.class, () -> dataSourceService);
    }
}
