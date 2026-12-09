package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * An agent that says nothing about its memory keeps its session and has it summarised once it no longer
 * fits: on a model of 1000 tokens, a history of 800 (about 3200 characters) is the most it is sent.
 */
@Timeout(30)
class DefaultMemoryTest {

    private static final String SUMMARY = "Ada asked about planets one to four.";
    /** About 400 tokens a turn: question and answer together. */
    private static final String ANSWER = "An answer that takes room. ".repeat(50);
    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("small-window")
            .maxRounds(5)
            .build();

    private final List<LlmPrompt> asked = new CopyOnWriteArrayList<>();
    private final List<LlmPrompt> summaryRequests = new CopyOnWriteArrayList<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            if (prompt.instructions().startsWith("Summarise the conversation")) {
                summaryRequests.add(prompt);
                return LlmAnswer.of(List.of(TurnMessage.assistant(SUMMARY)), Usage.of(1, 1));
            }
            asked.add(prompt);
            return LlmAnswer.of(List.of(TurnMessage.assistant(ANSWER)), Usage.of(10, 1));
        }

        @Override
        public OptionalInt contextWindowTokens(ModelSettings settings) {
            return OptionalInt.of(1000);
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @TempDir
    Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"memory", "files"})
    void a_long_conversation_is_summarised_once_it_outgrows_its_share_and_the_summary_is_sent_after(String kept) {
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder().modelGateway(model)
                .without(SessionTitleGeneratorPlugin.class);
        if (kept.equals("files")) {
            builder.plugin(new FileSessionRepositoryPlugin()).setting(InstallationSetting.DATA_DIRECTORY, directory);
        }
        try (SessionRuntime runtime = builder.build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
            int turns = 0;
            while (summaryRequests.isEmpty() && turns < 10) {
                turns++;
                assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Tell me about planet " + turns + ".")).status())
                        .isEqualTo(TurnStatus.COMPLETED);
            }
            assertThat(turns).as("the first turns fit and cost no summary").isGreaterThan(1);
            assertThat(summaryRequests).hasSize(1);
            assertThat(summaryRequests.get(0).history().get(0).text()).contains("planet 1");

            assertThat(asked.getLast().instructions()).as("the summary is in the request that made it")
                    .contains("Earlier conversation (summarized)", SUMMARY);
            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "And planet " + (turns + 1) + "?")).status())
                    .isEqualTo(TurnStatus.COMPLETED);
            LlmPrompt next = asked.getLast();
            assertThat(next.instructions()).as("and in the next one").contains(SUMMARY);
            assertThat(next.history()).extracting(TurnMessage::text).noneMatch(text -> text.contains("planet 1."));
            assertThat(summaryRequests).as("a summary only when the history no longer fits").hasSize(1);
        }
    }
}
