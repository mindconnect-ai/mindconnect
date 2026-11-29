package ai.mindconnect.llm.builder.pg;

import java.util.List;

import javax.sql.DataSource;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.adapter.pg.PgLlmRepositoryFactory;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;

/**
 * The Postgres store, in a class of its own so that the builder touches the optional modules
 * only when it calls here, after asking whether they are there; in a {@code pg} package
 * because only such a package works with JDBC.
 */
public final class PgLlmStoreFactory {

    private PgLlmStoreFactory() {
    }

    public static LlmRepositoryFactory create(DataSource dataSource, LlmScopeSupplier scope) {
        Json json = new Json(new JsonMapperFactory(List.of(new JavaTimeModule(), new LlmJsonModule())).create());
        return new PgLlmRepositoryFactory(Sql.of(dataSource, json), scope);
    }
}
