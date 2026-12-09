package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;

/** A runtime that keeps its sessions on files needs the file plugin and a directory, nothing more. */
@Timeout(20)
class SessionRuntimeOnFilesTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .build();

    /** How many messages each call carried. */
    private final List<Integer> messagesPerCall = new CopyOnWriteArrayList<>();
    private final LlmChatGateway model = (request, handler, cancellation, listener) -> {
        messagesPerCall.add(request.messages().size());
        handler.accept(new LlmChatStreamChunk.TextDelta("Hello."));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
    };

    @TempDir
    Path directory;

    private SessionRuntime runtime() {
        return new SessionRuntimeBuilder().chatGateway(model).defaultModel("fast")
                .plugin(new FileSessionRepositoryPlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void a_session_written_by_one_runtime_is_resumed_by_the_next_over_the_same_directory() {
        Session session;
        try (SessionRuntime before = runtime()) {
            session = before.sessionService().open(SessionSpec.of(ASSISTANT));
            assertThat(before.turnService().ask(session.id(), "Hi?")).isEqualTo("Hello.");
        }

        try (SessionRuntime after = runtime()) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();
            assertThat(resumed.id()).isEqualTo(session.id());
            assertThat(after.turnService().ask(resumed.id(), "And now?")).isEqualTo("Hello.");
        }

        // The second call carries the first exchange: the conversation came back from the files.
        assertThat(messagesPerCall).hasSize(2);
        assertThat(messagesPerCall.get(1)).isGreaterThan(messagesPerCall.get(0));
    }
}
