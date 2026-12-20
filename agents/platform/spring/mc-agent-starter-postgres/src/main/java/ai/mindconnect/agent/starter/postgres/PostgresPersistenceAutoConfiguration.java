package ai.mindconnect.agent.starter.postgres;

import ai.mindconnect.agent.starter.session.setting.ConditionalOnPersistence;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.agent.starter.postgres.pg.PostgresMcpStoreConfig;
import ai.mindconnect.jdbc.Sql;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

import javax.sql.DataSource;

/**
 * The application side of Postgres persistence, switched on by
 * {@code mindconnect.persistence.kind=postgres} (formerly {@code mindconnect.persistence}). The stores
 * in Postgres are on the class path through this starter and choose themselves in the runtime.
 *
 * <p>One pooled {@link DataSource}, the runtime's — a {@code DataSource} bean of the application's own
 * takes its place — which the session starter hands to the application as the bean {@code mindconnectDataSource};
 * the runtime builds the one {@link Sql} around its mapper from it, so a document in the database is the same
 * JSON the file store would have written. Every store creates its own tables on start (no migration tool).
 *
 * <pre>
 * mindconnect:
 *   persistence:
 *     kind: postgres
 *   datasource:            # formerly postgres
 *     url: jdbc:postgresql://localhost:5432/mindconnect
 *     username: mindconnect
 *     password: …
 * </pre>
 */
@AutoConfiguration
@ConditionalOnPersistence(Persistence.POSTGRES)
@Import(PostgresMcpStoreConfig.class)
public class PostgresPersistenceAutoConfiguration {
}
