package ai.mindconnect.initialdata.spring;

import ai.mindconnect.initialdata.InitialData;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InitialDataPatternResolverTest {

    @Test
    void the_resources_matching_a_pattern_are_entries_named_by_their_file() {
        List<InitialData> entries = InitialDataPatternResolver.resolve("classpath*:initial-data-test/things/*.json");

        assertThat(entries).extracting(InitialData::name).containsExactly("one.json");
        assertThat(entries).extracting(InitialData::id).containsExactly("one");
    }

    @Test
    void an_entry_reads_the_content_of_its_resource() throws IOException {
        InitialData entry = InitialDataPatternResolver.resolve("classpath:initial-data-test/things/*.json").get(0);

        try (InputStream in = entry.open()) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).contains("\"one\"");
        }
    }

    @Test
    void a_pattern_that_matches_nothing_has_no_entries() {
        assertThat(InitialDataPatternResolver.resolve("classpath*:initial-data-test/missing/*.json")).isEmpty();
    }

    @Test
    void a_folder_the_first_class_path_root_does_not_have_has_no_entries() {
        assertThat(InitialDataPatternResolver.resolve("classpath:initial-data-test/missing/*.json")).isEmpty();
    }
}
