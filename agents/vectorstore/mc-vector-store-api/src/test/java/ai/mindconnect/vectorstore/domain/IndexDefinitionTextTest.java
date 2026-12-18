package ai.mindconnect.vectorstore.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** An index definition printed into a log line or an exception message carries no database password. */
class IndexDefinitionTextTest {

    @Test
    void the_password_is_not_in_the_text_of_an_index() {
        IndexDefinition index = IndexDefinition.pgvector("archive").withTable("archive_chunks")
                .withDatabase("jdbc:postgresql://db.example.com/vectors", "indexer", "db-password-value")
                .withDescription("the archive");

        assertThat(index.toString()).contains("archive").doesNotContain("db-password-value");
    }
}
