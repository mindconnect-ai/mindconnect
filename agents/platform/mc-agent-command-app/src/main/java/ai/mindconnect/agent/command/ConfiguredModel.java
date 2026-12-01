package ai.mindconnect.agent.command;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.plugin.llm.ModelGatewayPlugin;
import ai.mindconnect.llm.adapter.file.FileLlmStorePlugin;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmGatewayPlugin;
import ai.mindconnect.llm.gateway.LlmRepositoryPlugin;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * The model configs of the home: every {@code llm-configs/*.json} in the stored form of an
 * {@link LlmConfig} — the format of the Spring CLI's seed files — or, where there is none, OpenAI's
 * {@value #DEFAULT_MODEL} with the key from {@code OPENAI_API_KEY}. The config an agent that names
 * none runs on is the {@code model} of the home's {@code settings.json}, else the first config by
 * file name. A {@code ${VAR}} in a config is resolved by the gateway when it calls the model; that the
 * key of the default config is there is checked before a turn starts, so a script learns it at once.
 * Beside them the runtime reads the configs stored in the data directory — the ones the Spring CLI
 * keeps there — and a stored config takes the place of one of the home's of the same name.
 */
final class ConfiguredModel implements ModelSource {

    static final String CONFIG_DIRECTORY = "llm-configs";
    static final String DEFAULT_MODEL = "gpt-6-luna";
    private static final int MAX_OUTPUT_TOKENS = 16_000;
    /** {@link #DEFAULT_MODEL}'s input window, as the seeded {@code openai-default} config states it. */
    private static final int CONTEXT_WINDOW_TOKENS = 922_000;

    private final EnvVarResolver environment;

    /** @param environment where the gateway finds the variables of a config: the process environment */
    ConfiguredModel(EnvVarResolver environment) {
        this.environment = environment;
    }

    @Override
    public void configure(ManagementRuntimeBuilder builder, Path home, boolean turn) {
        List<LlmConfig> configs = configs(home);
        LlmConfig chosen = chosen(configs, home);
        if (turn) {
            requireKey(resolved(chosen, configs));
        }
        // The home's configs are read beside the ones stored in the data directory, never stored
        // themselves: a stored config of the same name — written by the Spring CLI, say — wins.
        builder.defaultModel(chosen.name())
                .plugin(new LlmRepositoryPlugin(),
                        Plugin.of("llm-configs", into -> {
                            into.provide(ReadOnlyLlmConfigRepository.class, () -> new ReadOnlyLlmConfigRepository(configs));
                            into.provide(LlmModelBundle.class, LlmStandardModelBundle::create);
                        }),
                        new FileLlmStorePlugin(), new LlmGatewayPlugin(), new ModelGatewayPlugin());
    }

    /** The configs of the home, by file name; the built-in one where the home has none. */
    List<LlmConfig> configs(Path home) {
        Path directory = home.resolve(CONFIG_DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return List.of(builtIn());
        }
        ObjectMapper mapper = new JsonMapperFactory(List.of(new LlmJsonModule())).create();
        List<LlmConfig> configs = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(each -> each.getFileName().toString().endsWith(".json")).sorted().toList()) {
                configs.add(read(mapper, file));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + directory, e);
        }
        return configs.isEmpty() ? List.of(builtIn()) : configs;
    }

    /**
     * The config of the settings file's {@code model}, else the first.
     *
     * @throws CommandException with {@link ExitCode#WRONG_CALL} for a settings file that cannot be read
     *                          or names a model none of the configs is called
     */
    LlmConfig chosen(List<LlmConfig> configs, Path home) {
        Optional<String> named;
        try {
            named = SettingsFilePlugin.modelAmong(home, configs.stream().map(LlmConfig::name).toList());
        } catch (IllegalStateException e) {
            throw CommandException.of(ExitCode.WRONG_CALL, e.getMessage());
        }
        return named.flatMap(name -> configs.stream().filter(config -> config.name().equals(name)).findFirst())
                .orElse(configs.getFirst());
    }

    private static LlmConfig read(ObjectMapper mapper, Path file) {
        try {
            return mapper.readValue(file.toFile(), LlmConfig.class);
        } catch (IOException e) {
            throw CommandException.of(ExitCode.WRONG_CALL, "Cannot read the model config " + file + ": " + e.getMessage());
        }
    }

    private static LlmConfig resolved(LlmConfig chosen, List<LlmConfig> configs) {
        Function<String, LlmConfig> byName = name -> configs.stream()
                .filter(config -> config.name().equals(name)).findFirst().orElse(null);
        try {
            return chosen.resolveAlias(byName);
        } catch (IllegalStateException e) {
            throw CommandException.of(ExitCode.WRONG_CALL, e.getMessage());
        }
    }

    /**
     * A config that names no key needs none — a model on this machine. One that takes it from
     * variables needs each of them set; the message names the variables, never a value.
     */
    private void requireKey(LlmConfig config) {
        if (config.apiKey() == null || config.apiKey().isBlank()) {
            return;
        }
        String key;
        try {
            key = environment.resolve(config.apiKey());
        } catch (IllegalStateException unset) {
            key = "";
        }
        if (key.isBlank()) {
            throw CommandException.of(ExitCode.WRONG_CALL, "The model config \"" + config.name()
                    + "\" takes its API key from " + variables(config.apiKey()) + ", which is not set");
        }
    }

    private static List<String> variables(String value) {
        List<String> names = new ArrayList<>();
        Matcher placeholder = EnvVarResolver.PLACEHOLDER.matcher(value);
        while (placeholder.find()) {
            names.add(placeholder.group(1));
        }
        return names;
    }

    private static LlmConfig builtIn() {
        return new LlmConfig(LlmConfigId.random(), DEFAULT_MODEL, StandardLlmModelProvider.OPENAI, DEFAULT_MODEL,
                null, "${OPENAI_API_KEY}", 0.0, MAX_OUTPUT_TOKENS, Map.of(), CONTEXT_WINDOW_TOKENS, false, null, null, null,
                LlmConfigType.CHAT, null, List.of(), null);
    }
}
