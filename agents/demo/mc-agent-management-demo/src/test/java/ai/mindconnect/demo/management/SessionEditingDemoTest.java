package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Scope;

/**
 * What {@link SessionEditingDemo} claims, with a model the test speaks for: the rename shows in the
 * list, the answer after {@code changeAgent} comes from the German agent, and after
 * {@code deleteFrom} the first German answer is neither kept nor told to the model again.
 */
class SessionEditingDemoTest {

    private static final String THERMOS = "A thermos bottle keeps drinks hot or cold. (E)";
    private static final String FIRST_KETTLE = "Ein Wasserkocher kocht Wasser. (D)";
    private static final String SECOND_KETTLE = "Mit einem Wasserkocher macht man Wasser heiss. (D)";

    @TempDir
    Path data;

    @Test
    void renames_changes_the_agent_mid_conversation_and_asks_again_without_the_deleted_answer() {
        ScriptedModel english = new ScriptedModel().answer(THERMOS);
        ScriptedModel german = new ScriptedModel().answer(FIRST_KETTLE).answer(SECOND_KETTLE);
        ScriptedModel model = new ScriptedModel()
                .forAgent(SessionEditingDemo.ENGLISH.instructions(), english)
                .forAgent(SessionEditingDemo.GERMAN.instructions(), german);

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data).build()) {
            SessionId kitchen = SessionEditingDemo.run(runtime);

            assertThat(runtime.in(Scope.local()).sessionManagement().getSessions(SessionEditingDemo.ADA)).extracting(ManagedSession::title)
                    .containsExactlyInAnyOrder(Optional.of("Shopping list"), Optional.of("Household questions"));
            assertThat(english.requests()).hasSize(1);
            assertThat(german.requests()).hasSize(2);
            assertThat(german.requests().get(0).messages()).extracting(TurnMessage::text).contains(THERMOS);
            assertThat(german.requests().get(1).messages()).extracting(TurnMessage::text)
                    .contains(THERMOS).doesNotContain(FIRST_KETTLE)
                    .filteredOn(SessionEditingDemo.SECOND_QUESTION::equals).hasSize(1);
            assertThat(runtime.in(Scope.local()).sessionManagement().getMessages(kitchen)).extracting(message -> message.message().text())
                    .containsSubsequence(SessionEditingDemo.FIRST_QUESTION, THERMOS, SessionEditingDemo.SECOND_QUESTION,
                            SECOND_KETTLE)
                    .doesNotContain(FIRST_KETTLE);
            assertThat(model.requests()).isEmpty();
        }
    }
}
