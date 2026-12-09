package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A turn stopped while the model streams, on the real task queue and a session kept on files: what
 * the model had said until then stays in the conversation, as the loop promises, and the listeners a
 * plugin contributed hear the end on a thread that can still write.
 */
@Timeout(20)
class CancelledTurnOnFilesTest {

    private static final AgentDefinition STORYTELLER = AgentDefinition.builder()
            .name("storyteller")
            .description("Tells.")
            .instructions("You tell stories.")
            .model("any")
            .build();

    private final CountDownLatch streaming = new CountDownLatch(1);

    /** Streams a first sentence, then hangs until it is told to stop and fails as a closed connection does. */
    private final LlmChatGateway model = (request, handler, cancellation, listener) -> {
        CountDownLatch aborted = new CountDownLatch(1);
        cancellation.registerAbort(aborted::countDown);
        handler.accept(new LlmChatStreamChunk.TextDelta("Once upon a time"));
        streaming.countDown();
        try {
            aborted.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new IllegalStateException("connection closed");
    };

    /** For each event and piece a contributed listener heard: whether its thread was interrupted, as a write would find it. */
    private final PluginRegistry services = new DefaultPluginRegistry();
    private final List<String> heard = new CopyOnWriteArrayList<>();

    @TempDir
    Path directory;

    @Test
    void a_turn_stopped_while_the_model_streams_keeps_what_the_model_had_said() throws Exception {
        try (SessionRuntime runtime = new SessionRuntimeBuilder().registry(services)
                .chatGateway(model).defaultModel("fast")
                .plugin(new FileSessionRepositoryPlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .plugin(Plugin.of("listening", registry -> registry.contribute(SessionListener.class, new SessionListener() {
                    @Override
                    public void event(TurnEvent event) {
                        heard(event.kind());
                    }

                    @Override
                    public void delta(TurnDelta delta) {
                        heard("delta");
                    }

                    @Override
                    public void session(SessionLifecycleEvent event) {
                    }
                })))
                .without(SessionTitleGeneratorPlugin.class).build()) {
            TurnService turnService = services.get(TurnService.class);
            Session session = runtime.sessionService().open(SessionSpec.of(STORYTELLER));
            TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Tell me a long story."), TurnListener.NOBODY);
            assertThat(streaming.await(10, TimeUnit.SECONDS)).isTrue();

            runtime.turnService().cancel(turnId);

            assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
            assertThat(turnService.findTurn(turnId).orElseThrow().status()).isEqualTo(TurnStatus.CANCELLED);
            assertThat(runtime.sessionService().getMessages(session.id()))
                    .filteredOn(message -> message.type() == TurnMessage.Type.ASSISTANT)
                    .extracting(TurnMessage::text)
                    .containsExactly("Once upon a time");
            assertThat(heard).contains("delta", "cancelled").noneMatch(kind -> kind.endsWith(":interrupted"));
        }
    }

    private void heard(String kind) {
        heard.add(kind + (Thread.currentThread().isInterrupted() ? ":interrupted" : ""));
    }
}
