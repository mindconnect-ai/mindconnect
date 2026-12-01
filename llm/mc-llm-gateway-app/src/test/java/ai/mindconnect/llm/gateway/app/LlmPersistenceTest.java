package ai.mindconnect.llm.gateway.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** Where the gateway keeps its configs: the new key, the key of earlier releases, and what it follows. */
class LlmPersistenceTest {

    @Test
    void unset_it_keeps_its_configs_in_postgres() {
        assertThat(LlmPersistence.of(new MockEnvironment())).isEqualTo("postgres");
    }

    @Test
    void the_new_key_and_the_former_key_are_read_and_the_new_one_wins() {
        assertThat(LlmPersistence.of(new MockEnvironment().withProperty("mindconnect.llm.persistence", "memory")))
                .isEqualTo("memory");
        assertThat(LlmPersistence.of(new MockEnvironment().withProperty("mindconnect.llm.store", "memory")))
                .isEqualTo("memory");
        assertThat(LlmPersistence.of(new MockEnvironment().withProperty("mindconnect.llm.store", "memory")
                .withProperty("mindconnect.llm.persistence", "postgres"))).isEqualTo("postgres");
    }

    @Test
    void it_follows_the_persistence_where_that_names_a_store_it_has() {
        assertThat(LlmPersistence.of(new MockEnvironment().withProperty("mindconnect.persistence", "memory")))
                .isEqualTo("memory");
        assertThat(LlmPersistence.of(new MockEnvironment().withProperty("mindconnect.persistence", "file")))
                .as("no store on files: its own default").isEqualTo("postgres");
    }

    @Test
    void a_store_it_does_not_have_is_refused() {
        assertThatThrownBy(() -> LlmPersistence.of(new MockEnvironment().withProperty("mindconnect.llm.persistence", "file")))
                .hasMessageContaining("memory or postgres");
    }
}
