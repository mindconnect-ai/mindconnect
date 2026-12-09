package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * What belongs to a session is kept with it: a runtime over the same directory resumes a session with
 * its summary, the tools approved for it and the tools it found.
 */
@Timeout(30)
class SessionStateAfterRestartTest {

    private static final String SUMMARY = "Ada ran bash and found the PDF reader.";
    private static final String LONG = "Here is a long answer that fills the little room the memory leaves. ".repeat(4);
    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash"), ToolBinding.deferred("read_pdf")))
            .maxRounds(10)
            // Compacted early: a budget of a few dozen tokens.
            .metadata("memory", Map.of("strategy", "compact", "maxConversationRatio", 0.0004))
            .build();

    /** The model's answers to the turns, in order; a request to summarise is answered with the summary. */
    private final Deque<TurnMessage> answers = new ArrayDeque<>();
    private final List<LlmPrompt> asked = new CopyOnWriteArrayList<>();
    /** What each request to summarise was given. */
    private final List<String> summarised = new CopyOnWriteArrayList<>();
    /** What the model answers a request to summarise with: runtime by runtime, so a fresh summary shows. */
    private volatile String summary = SUMMARY;
    private final ModelGateway model = new ModelGateway() {
        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            if (prompt.instructions().startsWith("Summarise the conversation")) {
                summarised.add(prompt.history().stream().map(TurnMessage::text).toList().toString());
                return LlmAnswer.of(List.of(TurnMessage.assistant(summary)), Usage.of(1, 1));
            }
            asked.add(prompt);
            return LlmAnswer.of(List.of(answers.pop()), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @TempDir
    Path directory;

    private SessionRuntime runtime() {
        return new SessionRuntimeBuilder().modelGateway(model)
                // Changes things: asks, and an approval for the session counts (an ask rule would ask every time).
                .tool(Tool.needingApproval(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")),
                        call -> "ran bash")))
                .tool(Tool.of(new ToolDefinition("read_pdf", "Reads a PDF file.", Map.of("type", "object")),
                        call -> "read"))
                .plugin(new FileSessionRepositoryPlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void a_resumed_session_has_its_summary_its_approvals_and_the_tools_it_found() {
        Session session;
        try (SessionRuntime before = runtime()) {
            session = before.sessionService().open(SessionSpec.of(AGENT));
            // Bash, allowed for the rest of the session.
            answers.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
            answers.add(TurnMessage.assistant(LONG));
            Turn asking = before.turnService().run(TurnRequest.text(session.id(), "Run bash."));
            assertThat(asking.waitsForAnswer()).isTrue();
            assertThat(before.turnService().resume(asking.id(), InterruptionAnswer.approveForSession(asking.interruptions().get(0).id()))
                    .status()).isEqualTo(TurnStatus.COMPLETED);
            // The PDF reader, found through the tool search.
            answers.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "tool_search", Map.of("query", "pdf")))));
            answers.add(TurnMessage.assistant(LONG));
            assertThat(before.turnService().run(TurnRequest.text(session.id(), "Find something that reads PDFs.")).status()).isEqualTo(TurnStatus.COMPLETED);
        }

        assertThat(summarised).as("compacted before the restart").isNotEmpty();
        summary = "A summary made after the restart.";
        int summarisedBefore = summarised.size();

        try (SessionRuntime after = runtime()) {
            Session resumed = after.sessionService().findSession(session.id()).orElseThrow();
            int before = asked.size();
            answers.add(TurnMessage.toolCalls(List.of(ToolCall.of("c3", "bash", Map.of()))));
            answers.add(TurnMessage.assistant("Done again."));

            Turn again = after.turnService().run(TurnRequest.text(resumed.id(), "Run bash again."));

            // The approval held: bash ran without asking.
            assertThat(again.status()).isEqualTo(TurnStatus.COMPLETED);
            LlmPrompt first = asked.get(before);
            // The tool it found is still offered.
            assertThat(first.tools()).extracting(ToolDefinition::name).contains("read_pdf");
            // The summary made before the restart is what came back: in front of what is left of the
            // conversation, or — where the conversation grew past the room again — in what is summarised now.
            String sent = first.instructions() + first.history().stream().map(TurnMessage::text).toList();
            List<String> summarisedNow = summarised.subList(summarisedBefore, summarised.size());
            assertThat(sent.contains(SUMMARY) || summarisedNow.stream().anyMatch(input -> input.contains(SUMMARY)))
                    .as("the summary from before the restart was found").isTrue();
        }
    }
}
