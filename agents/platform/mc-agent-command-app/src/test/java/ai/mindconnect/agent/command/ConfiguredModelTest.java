package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/** The model configs of the home, the default among them, and the key checked before a turn; no model is called. */
@Timeout(60)
class ConfiguredModelTest {

    private static final String OPENAI = """
            {
              "id": "00000001-0000-0000-0000-000000000003",
              "name": "openai-default",
              "provider": "OPENAI",
              "model": "${OPENAI_MODEL:gpt-5.4-mini}",
              "baseUrl": "https://api.openai.com",
              "apiKey": "${MC_TEST_ORGANISATION}${MC_TEST_KEY}",
              "defaultTemperature": 0.7,
              "maxOutputTokens": 4096,
              "additionalParams": {},
              "contextWindowTokens": 128000,
              "capabilities": ["TOOL_CALLING", "VISION", "DOCUMENTS"]
            }
            """;
    private static final String ALIAS = """
            {"id": "00000001-0000-0000-0000-000000000001", "name": "agent-default", "isAlias": true,
             "delegatesTo": "openai-default"}
            """;
    private static final String LM_STUDIO = """
            {"id": "00000001-0000-0000-0000-000000000004", "name": "lm-studio-default", "provider": "LM_STUDIO",
             "model": "local-model", "baseUrl": "http://localhost:1234", "defaultTemperature": 0.7,
             "maxOutputTokens": 4096, "additionalParams": {}}
            """;

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ConfiguredModel unset = new ConfiguredModel(EnvVarResolver.none());

    @Test
    void the_configs_are_read_from_the_homes_llm_configs_in_the_format_of_the_seed_files() throws IOException {
        configs(Map.of("agent-default.json", ALIAS, "openai-default.json", OPENAI, "lm-studio-default.json", LM_STUDIO));

        List<LlmConfig> configs = unset.configs(home);

        assertThat(configs).extracting(LlmConfig::name)
                .containsExactly("agent-default", "lm-studio-default", "openai-default");
        assertThat(configs.get(2).provider()).isEqualTo(StandardLlmModelProvider.OPENAI);
        assertThat(configs.get(2).apiKey()).isEqualTo("${MC_TEST_ORGANISATION}${MC_TEST_KEY}");
        assertThat(unset.chosen(configs, home).name()).isEqualTo("agent-default");
    }

    @Test
    void a_config_stored_in_the_data_directory_is_read_beside_the_homes_and_wins_over_one_of_its_name()
            throws IOException {
        configs(Map.of("openai-default.json", OPENAI, "lm-studio-default.json", LM_STUDIO));
        try (var first = runtimeOver(home)) {
            first.repository().save(LlmConfig.builder().name("openai-default").provider(StandardLlmModelProvider.OPENAI)
                    .model("stored-model").apiKey("${OPENAI_API_KEY}").build());
            first.repository().save(LlmConfig.builder().name("stored-only").provider(StandardLlmModelProvider.LM_STUDIO)
                    .model("other").build());
        }

        try (var next = runtimeOver(home)) {
            assertThat(next.repository().findByName("openai-default").orElseThrow().model()).isEqualTo("stored-model");
            assertThat(next.repository().findByName("stored-only")).isPresent();
            assertThat(next.repository().findByName("lm-studio-default").orElseThrow().model()).isEqualTo("local-model");
        }
        try (var files = Files.walk(home.resolve("data"))) {
            assertThat(files.map(Path::toString)).noneMatch(path -> path.contains("lm-studio-default"));
        }
    }

    /** A runtime of the program's over the home, and the LLM configs it reads; closed together. */
    private RuntimeWithRegistry runtimeOver(Path over) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().registry(registry).home(over);
        unset.configure(builder, over, false);
        return new RuntimeWithRegistry(builder.build(), registry);
    }

    private record RuntimeWithRegistry(ManagementRuntime runtime, PluginRegistry registry) implements AutoCloseable {

        LlmConfigRepository repository() {
            return registry.get(LlmConfigRepository.class);
        }

        @Override
        public void close() {
            runtime.close();
        }
    }

    @Test
    void the_default_model_is_the_one_the_homes_settings_file_names() throws IOException {
        configs(Map.of("openai-default.json", OPENAI, "lm-studio-default.json", LM_STUDIO));
        Files.writeString(home.resolve("settings.json"), "{\"model\": \"openai-default\"}");

        assertThat(unset.chosen(unset.configs(home), home).name()).isEqualTo("openai-default");
    }

    @Test
    void a_model_the_settings_file_names_that_no_config_has_is_a_wrong_call() throws IOException {
        configs(Map.of("lm-studio-default.json", LM_STUDIO));
        Files.writeString(home.resolve("settings.json"), "{\"model\": \"nowhere\"}");

        assertThatThrownBy(() -> unset.chosen(unset.configs(home), home)).isInstanceOf(CommandException.class)
                .hasMessageContaining("nowhere").extracting(e -> ((CommandException) e).exitCode())
                .isEqualTo(ExitCode.WRONG_CALL);
    }

    @Test
    void without_configs_in_the_home_the_model_is_openai_with_the_key_from_the_environment() throws IOException {
        LlmConfig missing = unset.configs(home).getFirst();
        Files.createDirectories(home.resolve(ConfiguredModel.CONFIG_DIRECTORY));
        LlmConfig empty = unset.configs(home).getFirst();

        for (LlmConfig config : List.of(missing, empty)) {
            assertThat(config.name()).isEqualTo(ConfiguredModel.DEFAULT_MODEL);
            assertThat(config.model()).isEqualTo(ConfiguredModel.DEFAULT_MODEL);
            assertThat(config.provider()).isEqualTo(StandardLlmModelProvider.OPENAI);
            assertThat(config.apiKey()).isEqualTo("${OPENAI_API_KEY}");
            assertThat(config.contextWindowTokens()).isEqualTo(922_000);
        }
    }

    @Test
    void a_turn_whose_model_has_no_key_is_refused_with_exit_two_before_it_starts_and_no_key_is_printed()
            throws IOException {
        configs(Map.of("agent-default.json", ALIAS, "openai-default.json", OPENAI));
        CommandRunner mc = new CommandRunner(home, project,
                new ConfiguredModel(EnvVarResolver.of(Map.of("MC_TEST_ORGANISATION", "org-secret-value"))));

        String session = mc.open();
        Outcome asked = mc.run("ask", session, "Hi.");

        assertThat(asked.exitCode()).isEqualTo(2);
        assertThat(asked.err()).contains("openai-default", "MC_TEST_KEY").doesNotContain("org-secret-value")
                .doesNotContain("Usage:");
        assertThat(asked.out()).doesNotContain("org-secret-value");
        assertThat(mc.run("--json", "session", "show", session, "--messages").json().get("messages")).isEmpty();
    }

    @Test
    void a_model_on_this_machine_without_a_key_and_a_model_whose_key_is_set_pass_the_check() throws IOException {
        configs(Map.of("lm-studio-default.json", LM_STUDIO, "openai-default.json", OPENAI));
        ConfiguredModel keyed = new ConfiguredModel(EnvVarResolver.of(
                Map.of("MC_TEST_ORGANISATION", "org", "MC_TEST_KEY", "key")));

        assertThat(new CommandRunner(home, project, unset).run("session", "list").exitCode()).isZero();
        Files.writeString(home.resolve("settings.json"), "{\"model\": \"openai-default\"}");
        assertThatCode(() -> keyed.configure(new ManagementRuntimeBuilder(), home, true))
                .doesNotThrowAnyException();
    }

    private void configs(Map<String, String> files) throws IOException {
        Path directory = Files.createDirectories(home.resolve(ConfiguredModel.CONFIG_DIRECTORY));
        for (Map.Entry<String, String> file : files.entrySet()) {
            Files.writeString(directory.resolve(file.getKey()), file.getValue());
        }
    }
}
