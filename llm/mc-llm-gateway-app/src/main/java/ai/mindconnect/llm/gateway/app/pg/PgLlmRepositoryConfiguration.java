package ai.mindconnect.llm.gateway.app.pg;

import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.adapter.pg.PgLlmRepositoryFactory;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import org.springframework.context.annotation.Conditional;
import ai.mindconnect.llm.gateway.app.LlmPersistence;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Configs and prices in Postgres, the default store: both tables created on
 * start, documents stored in the form mc-llm-jackson gives them. Apart from the
 * rest of the wiring because only a pg package touches JDBC.
 */
@Configuration
@Conditional(LlmPersistence.InPostgres.class)
class PgLlmRepositoryConfiguration {

    @Bean
    PgLlmRepositoryFactory pgLlmRepositoryFactory(DataSource dataSource, LlmScopeSupplier scope) {
        Json json = new Json(Json.defaults().mapper().copy().registerModule(new LlmJsonModule()));
        return new PgLlmRepositoryFactory(Sql.of(dataSource, json), scope);
    }

    @Bean
    LlmConfigRepository pgLlmConfigRepository(PgLlmRepositoryFactory factory) {
        return factory.llmConfigRepository();
    }

    @Bean
    LlmPriceRepository pgLlmPriceRepository(PgLlmRepositoryFactory factory) {
        return factory.llmPriceRepository();
    }
}
