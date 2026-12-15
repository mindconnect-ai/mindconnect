package ai.mindconnect.agent.starter.scripted;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmChatResponse;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmProviderException;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

class ScriptedChatModelTest {

    private static final List<ToolDefinition> TOOLS = List.of(new ToolDefinition("echo", "Echoes.", Map.of()));
    private static final String SCRIPT = """
            #script
            call echo {"text":"a"}
            +call echo {"text":"b"}
            answer Got {results}.
            """;

    private final ScriptedChatModel model = new ScriptedChatModel(new ObjectMapper());

    @Test
    void the_first_round_makes_the_calls_of_its_step_in_parallel() {
        LlmChatResponse response = model.chat(null, request(List.of(LlmMessage.user(SCRIPT)), TOOLS));

        assertThat(response.toolCalls()).extracting(ToolCall::name).containsExactly("echo", "echo");
        assertThat(response.toolCalls()).extracting(call -> call.arguments().get("text")).containsExactly("a", "b");
    }

    @Test
    void the_next_round_answers_with_the_results_of_the_calls() {
        List<LlmMessage> history = List.of(LlmMessage.user(SCRIPT),
                LlmMessage.assistantWithToolCalls(List.of(new ToolCall("1", "echo", Map.of()),
                        new ToolCall("2", "echo", Map.of()))),
                LlmMessage.tool("1", "a"), LlmMessage.tool("2", "b"));

        assertThat(model.chat(null, request(history, TOOLS)).text()).isEqualTo("Got a | b.");
    }

    @Test
    void a_message_without_a_script_is_quoted() {
        assertThat(model.chat(null, request(List.of(LlmMessage.user("Hello there")), TOOLS)).text())
                .isEqualTo("Scripted reply to: Hello there");
    }

    @Test
    void a_call_without_tools_on_offer_answers_instead() {
        String loop = "#script\nloop echo {}";

        assertThat(model.chat(null, request(List.of(LlmMessage.user(loop)), TOOLS)).toolCalls()).hasSize(1);
        assertThat(model.chat(null, request(List.of(LlmMessage.user(loop)), List.of())).text())
                .isEqualTo("Answered without tools.");
    }

    @Test
    void a_failing_step_fails_as_a_provider_does_and_is_reported() {
        List<LlmCallEvent> reported = new ArrayList<>();

        assertThatThrownBy(() -> model.chatStreaming(null, request(List.of(LlmMessage.user("#script\nfail 400 Nope")),
                TOOLS), chunk -> { }, new Cancellation(), reported::add))
                .isInstanceOf(LlmProviderException.class).hasMessage("Nope");
        assertThat(reported).singleElement().extracting(LlmCallEvent::errorStatus).isEqualTo(400);
    }

    @Test
    void a_line_the_syntax_does_not_know_is_answered_with_the_error() {
        assertThat(model.chat(null, request(List.of(LlmMessage.user("#script\njump high")), TOOLS)).text())
                .isEqualTo("Script error: Unknown script line: jump high");
    }

    @Test
    void a_held_step_ends_without_done_when_it_is_cancelled() throws Exception {
        Cancellation cancellation = new Cancellation();
        List<LlmChatStreamChunk> chunks = new ArrayList<>();
        CompletableFuture<Void> call = CompletableFuture.runAsync(() -> model.chatStreaming(null,
                request(List.of(LlmMessage.user("#script\nhold 60000\nanswer late")), TOOLS), chunks::add,
                cancellation, event -> { }));

        cancellation.cancel();

        call.get(5, TimeUnit.SECONDS);
        assertThat(chunks).isEmpty();
    }

    @Test
    void the_provider_is_offered_only_when_switched_on() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ScriptedModelAutoConfiguration.class));

        runner.run(context -> assertThat(context).doesNotHaveBean(Plugin.class));
        runner.withPropertyValues("mindconnect.llm.scripted.enabled=true").run(context -> {
            PluginRegistry registry = new DefaultPluginRegistry();
            registry.install(context.getBean(Plugin.class));
            assertThat(registry.all(LlmModelProvider.class)).singleElement()
                    .extracting(LlmModelProvider::id).isEqualTo("SCRIPTED");
            assertThat(registry.all(LlmModelBundle.class)).singleElement()
                    .satisfies(bundle -> assertThat(bundle.chatModel()).containsKey(ScriptedModelProvider.SCRIPTED.providerId()));
        });
    }

    private static LlmChatModelRequest request(List<LlmMessage> messages, List<ToolDefinition> tools) {
        return new LlmChatModelRequest("scripted", messages, tools, ToolChoice.AUTO, 0, 100, null);
    }
}
