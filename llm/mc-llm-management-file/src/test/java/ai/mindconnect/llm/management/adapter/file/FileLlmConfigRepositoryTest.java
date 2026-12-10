package ai.mindconnect.llm.management.adapter.file;

import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class FileLlmConfigRepositoryTest {

    @TempDir
    Path dir;

    /** The builder's mapper, which fails on unknown properties — the strictest a host hands the store. */
    private final ObjectMapper strict = new ObjectMapper().registerModule(new JavaTimeModule())
            .registerModule(new LlmJsonModule());

    @Test
    void the_configs_are_listed_by_name() {
        FileLlmConfigRepository repo = new FileLlmConfigRepository(dir, strict, TenantScope.fixed("test"));
        repo.save(LlmConfig.of("luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna"));
        repo.save(LlmConfig.alias("agent-default", "luna"));
        repo.save(LlmConfig.of("bonsai", StandardLlmModelProvider.LM_STUDIO, "bonsai-27b"));

        assertThat(repo.findAll()).extracting(LlmConfig::name).containsExactly("agent-default", "bonsai", "luna");
    }

    @Test
    void a_config_written_with_a_field_this_version_does_not_know_still_loads() throws IOException {
        FileLlmConfigRepository repo = new FileLlmConfigRepository(dir, strict, TenantScope.fixed("test"));
        LlmConfig stored = LlmConfig.of("local", StandardLlmModelProvider.LM_STUDIO, "qwen")
                .withBaseUrl("http://localhost:1234");
        repo.save(stored);
        Path file = fileOf(stored);
        Files.writeString(file, Files.readString(file).replaceFirst("\\{", "{\"fieldFromTheFuture\":true,"));

        assertThat(repo.findById(stored.id())).map(LlmConfig::model).contains("qwen");
    }

    private Path fileOf(LlmConfig config) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(p -> p.getFileName().toString().equals(config.id().value() + ".json"))
                    .findFirst().orElseThrow();
        }
    }
}
