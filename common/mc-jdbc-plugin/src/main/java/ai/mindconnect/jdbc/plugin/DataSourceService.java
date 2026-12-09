package ai.mindconnect.jdbc.plugin;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;

/**
 * The data sources of an installation, by name: {@code default} unless a store names another, each
 * configured by its {@link DataSourceSetting}. A service of the registry:
 * {@code registry.get(DataSourceService.class)}.
 */
public interface DataSourceService {

    String DEFAULT = "default";

    /**
     * The data source of {@code name}; {@code null} is {@link #DEFAULT}.
     *
     * @throws IllegalStateException when no url is set for it
     */
    DataSource get(String name);

    /** The default data source. */
    default DataSource get() {
        return get(DEFAULT);
    }

    /** {@link Sql} on the data source of {@code name}, writing JSON with {@code mapper}: what a Postgres store works on. */
    default Sql sql(String name, ObjectMapper mapper) {
        return Sql.of(get(name), new Json(mapper));
    }

    /** Whether {@code name} means the default data source. */
    static boolean isDefault(String name) {
        return name == null || DEFAULT.equals(name);
    }
}
