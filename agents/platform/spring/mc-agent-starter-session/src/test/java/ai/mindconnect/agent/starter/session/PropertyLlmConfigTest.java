package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.NestedExceptionUtils;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * An application whose only LLM config stands in its properties: an agent that names no model answers
 * through the routing gateway on that config, and the store holds nothing afterwards, on disk or in it.
 */
class PropertyLlmConfigTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "luna")
            .withDescription("Answers.")
            .withInstructions("You answer.");

    @TempDir
    Path dataDirectory;

    /** Written by the turn's thread and by the title's background worker. */
    private final List<String> asked = new CopyOnWriteArrayList<>();

    /** OpenAI's chat model as a script: it notes the model and key it was called with and answers. */
    private final LlmChatModel openAi = (endpoint, request, handler, cancellation, listener) -> {
        asked.add(request.model() + " " + endpoint.apiKey() + " " + endpoint.baseUrl());
        handler.accept(new LlmChatStreamChunk.TextDelta("Canberra."));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
    };

    private ApplicationContextRunner application() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.persistence=file",
                        "mindconnect.llm.configs.luna.provider=openai",
                        "mindconnect.llm.configs.luna.model=gpt-6-luna",
                        "mindconnect.llm.configs.luna.api-key=${LUNA_TEST_KEY:not-a-real-key}")
                .withBean(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")))
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                // The routing gateway of the runtime, over its configs, with a scripted OpenAI behind it.
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "scripted-openai";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> new DefaultLlmChatGateway(
                                registry.get(LlmConfigRepository.class),
                                Map.of(new LlmModelProviderId(StandardLlmModelProvider.OPENAI.id()), openAi),
                                registry.get(SecretResolver.class)));
                    }
                });
    }

    @Test
    void an_agent_naming_a_config_of_the_properties_answers_on_it_and_nothing_is_stored() {
        application().run(context -> {
            SessionService sessions = context.getBean(PluginRegistry.class).get(SessionService.class);
            Session session = sessions.createSession(SessionSpec.of(ASSISTANT));

            assertThat(context.getBean(PluginRegistry.class).get(TurnService.class).ask(session.id(), "What is the capital of Australia?")).isEqualTo("Canberra.");
            // The first turn starts the title in the background; until it is stored, the model may still be
            // asked and the session's file may still be written.
            assertThat(titleOf(sessions, session.id())).isEqualTo("Canberra.");
            assertThat(asked).as("the answer, then the title").containsExactly(
                    "gpt-6-luna not-a-real-key https://api.openai.com",
                    "gpt-6-luna not-a-real-key https://api.openai.com");

            LlmConfigRepository configs = context.getBean(PluginRegistry.class).get(LlmConfigRepository.class);
            assertThat(configs.findAll()).extracting(LlmConfig::name).containsExactly("luna");
            assertThat(configs.findByName("luna")).get().extracting(LlmConfig::apiKey)
                    .isEqualTo("${LUNA_TEST_KEY:not-a-real-key}");
            assertThat(context.getBean(PluginRegistry.class).get(LlmRepositoryFactory.class).llmConfigRepository()
                    .findAll()).as("the store").isEmpty();
            assertThat(filesMentioning("gpt-6-luna")).as("files under the data directory").isEmpty();
        });
    }

    @Test
    void a_config_of_the_properties_is_neither_changed_nor_deleted() {
        application().run(context -> {
            LlmConfigRepository configs = context.getBean(PluginRegistry.class).get(LlmConfigRepository.class);
            LlmConfig luna = configs.findByName("luna").orElseThrow();

            assertThatThrownBy(() -> configs.save(luna.withApiKey("${OTHER_KEY}")))
                    .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("'luna' is read-only");
            assertThatThrownBy(() -> configs.deleteById(luna.id()))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(configs.findByName("luna")).contains(luna);
        });
    }

    @Test
    void a_wrong_config_stops_the_start_and_names_its_property() {
        application().withPropertyValues("mindconnect.llm.configs.luna.provider=openia")
                .run(context -> assertThat(NestedExceptionUtils.getMostSpecificCause(context.getStartupFailure()))
                        .hasMessageStartingWith("mindconnect.llm.configs.luna.provider 'openia' is no provider"));
    }

    private static String titleOf(SessionService sessions, SessionId sessionId) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (Instant.now().isBefore(deadline)) {
            Object title = sessions.findSession(sessionId).orElseThrow().metadata().get(SessionTitleGeneratorPlugin.TITLE);
            if (title != null) {
                return title.toString();
            }
            Thread.sleep(10);
        }
        throw new AssertionError("no title within 10 s");
    }

    private List<Path> filesMentioning(String text) throws IOException {
        try (Stream<Path> files = Files.walk(dataDirectory)) {
            return files.filter(Files::isRegularFile).filter(file -> {
                try {
                    return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains(text);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }).toList();
        }
    }
}
