package ai.mindconnect.agent.starter.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.zaxxer.hikari.HikariDataSource;

import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.plugin.UserRepositoryFactory;

/**
 * Every key that reaches the database does what it did when this starter made the pool itself:
 * {@code mindconnect.datasource.*}, the former {@code mindconnect.postgres.*}, both kinds of
 * {@code mindconnect.persistence}, the empty user and password of the applications' configuration, and
 * {@code spring.datasource.*}, which the agent applications never read. Against a real Postgres, or skipped:
 * {@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}
 */
class PostgresPropertyKeysTest {

    private static final String URL = System.getenv().getOrDefault(
            "MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres");
    private static final String USER = System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres");
    private static final String PASSWORD = System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test");
    private static final String SCHEMA = "starter_property_keys_test";

    @TempDir
    Path dataDirectory;

    @BeforeEach
    void requirePostgres() {
        try (Connection c = DriverManager.getConnection(URL, USER, PASSWORD)) {
            assumeTrue(c.isValid(2));
            c.createStatement().execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE; CREATE SCHEMA " + SCHEMA);
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable at " + URL + " — skipping");
        }
    }

    @Test
    void the_datasource_keys_make_the_pool_the_runtime_and_the_application_share() {
        runner("mindconnect.persistence.kind=postgres", "mindconnect.datasource.url=" + url(),
                "mindconnect.datasource.username=" + USER, "mindconnect.datasource.password=" + PASSWORD,
                "mindconnect.datasource.pool-size=3")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HikariDataSource pool = (HikariDataSource) context.getBean("mindconnectDataSource");
                    assertThat(pool.getJdbcUrl()).isEqualTo(url());
                    assertThat(pool.getUsername()).isEqualTo(USER);
                    assertThat(pool.getMaximumPoolSize()).isEqualTo(3);
                    assertThat(context.getBean(PluginRegistry.class).get(DataSource.class)).isSameAs(pool);
                    assertThat(context.getBean(DataSource.class)).isSameAs(pool);
                    assertThat(context.getBean(PluginRegistry.class).get(Sql.class).scalar("SELECT 1", Integer.class)).isEqualTo(1);
                });
    }

    @Test
    void the_former_postgres_keys_still_make_it() {
        runner("mindconnect.persistence=postgres", "mindconnect.postgres.url=" + url(),
                "mindconnect.postgres.username=" + USER, "mindconnect.postgres.password=" + PASSWORD,
                "mindconnect.postgres.pool-size=4")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HikariDataSource pool = (HikariDataSource) context.getBean("mindconnectDataSource");
                    assertThat(pool.getJdbcUrl()).isEqualTo(url());
                    assertThat(pool.getUsername()).isEqualTo(USER);
                    assertThat(pool.getMaximumPoolSize()).isEqualTo(4);
                    try (Connection connection = pool.getConnection()) {
                        assertThat(connection.isValid(2)).isTrue();
                    }
                });
    }

    @Test
    void the_new_keys_win_over_the_former_ones_and_the_pool_holds_ten_unless_set() {
        runner("mindconnect.persistence=postgres", "mindconnect.datasource.url=" + url(),
                "mindconnect.postgres.url=jdbc:postgresql://nowhere.invalid/none",
                "mindconnect.datasource.username=" + USER, "mindconnect.postgres.username=nobody",
                "mindconnect.datasource.password=" + PASSWORD)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HikariDataSource pool = (HikariDataSource) context.getBean("mindconnectDataSource");
                    assertThat(pool.getJdbcUrl()).isEqualTo(url());
                    assertThat(pool.getUsername()).isEqualTo(USER);
                    assertThat(pool.getMaximumPoolSize()).isEqualTo(10);
                });
    }

    /** As the applications' configuration has it without MC_POSTGRES_USER and MC_POSTGRES_PASSWORD: the url carries them. */
    @Test
    void an_empty_user_and_password_leave_them_to_the_url() {
        String withCredentials = url() + "&user=" + USER + "&password=" + PASSWORD;
        runner("mindconnect.persistence=postgres", "mindconnect.postgres.url=" + withCredentials,
                "mindconnect.postgres.username=", "mindconnect.postgres.password=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HikariDataSource pool = (HikariDataSource) context.getBean("mindconnectDataSource");
                    assertThat(pool.getUsername()).isNull();
                    assertThat(pool.getPassword()).isNull();
                    try (Connection connection = pool.getConnection()) {
                        assertThat(connection.isValid(2)).isTrue();
                    }
                });
    }

    @Test
    void the_stores_are_in_postgres_under_both_keys_of_the_persistence() {
        for (String persistence : new String[] {"mindconnect.persistence=postgres", "mindconnect.persistence.kind=postgres"}) {
            runner(persistence, "mindconnect.datasource.url=" + url(), "mindconnect.datasource.username=" + USER,
                    "mindconnect.datasource.password=" + PASSWORD)
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context.getBean(PluginRegistry.class).get(UserRepositoryFactory.class)
                                .getClass().getName()).as(persistence).startsWith("ai.mindconnect.user.adapter.pg.PgUserPlugin");
                    });
        }
    }

    @Test
    void the_spring_datasource_keys_do_not_reach_the_runtime() {
        runner("mindconnect.persistence=postgres", "mindconnect.datasource.url=" + url(),
                "mindconnect.datasource.username=" + USER, "mindconnect.datasource.password=" + PASSWORD,
                "spring.datasource.url=jdbc:postgresql://nowhere.invalid/none", "spring.datasource.username=nobody")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HikariDataSource pool = (HikariDataSource) context.getBean("mindconnectDataSource");
                    assertThat(pool.getJdbcUrl()).isEqualTo(url());
                    assertThat(pool.getUsername()).isEqualTo(USER);
                });
    }

    @Test
    void without_a_url_the_application_does_not_start() {
        runner("mindconnect.persistence=postgres")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("datasource.url"));
    }

    @Test
    void a_data_source_a_plugin_of_the_application_hands_in_is_the_runtimes_and_needs_no_url() {
        PGSimpleDataSource own = ownDataSource();
        runner("mindconnect.persistence=postgres")
                .withBean("ownDataSource", DataSource.class, () -> own)
                .withBean("ownDataSourcePlugin", Plugin.class, () -> Plugin.of("own-data-source",
                        registry -> registry.provide(DataSource.class, () -> own)))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean("mindconnectDataSource");
                    assertThat(context.getBean(DataSource.class)).isSameAs(own);
                    assertThat(context.getBean(PluginRegistry.class).get(DataSource.class)).isSameAs(own);
                    assertThat(context.getBean(PluginRegistry.class).get(Sql.class).scalar("SELECT 1", Integer.class)).isEqualTo(1);
                });
    }

    @Test
    void a_data_source_bean_of_the_application_that_no_plugin_hands_in_is_not_the_runtimes() {
        PGSimpleDataSource own = ownDataSource();
        runner("mindconnect.persistence=postgres", "mindconnect.datasource.url=" + url(),
                "mindconnect.datasource.username=" + USER, "mindconnect.datasource.password=" + PASSWORD)
                .withBean("ownDataSource", DataSource.class, () -> own)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    // Spring keeps the application's for the application; the runtime works on its own pool.
                    assertThat(context.getBean(DataSource.class)).isSameAs(own);
                    assertThat(context.getBean(PluginRegistry.class).get(DataSource.class))
                            .isInstanceOf(HikariDataSource.class).isNotSameAs(own);
                });
    }

    private static PGSimpleDataSource ownDataSource() {
        PGSimpleDataSource own = new PGSimpleDataSource();
        own.setUrl(url());
        own.setUser(USER);
        own.setPassword(PASSWORD);
        return own;
    }

    private static String url() {
        return URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
    }

    private ApplicationContextRunner runner(String... properties) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PostgresPersistenceAutoConfiguration.class, SessionAutoConfiguration.class))
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.namespace=starter-property-keys-test",
                        "mindconnect.migrations.enabled=false")
                .withPropertyValues(properties)
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }
}
