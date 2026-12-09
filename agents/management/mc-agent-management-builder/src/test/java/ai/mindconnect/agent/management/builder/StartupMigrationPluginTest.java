package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.session.domain.SessionSpec;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.migration.earlier.EarlierRuntimeMigration;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/**
 * What a program writes is data of this version: the migrations of the installation's own
 * namespace run before the program's first call, and none of them takes a session the program
 * has just opened for one of an earlier version.
 */
@Timeout(30)
class StartupMigrationPluginTest {

    @TempDir
    Path data;

    @Test
    void sessions_a_program_opens_on_a_fresh_store_are_not_migrated() {
        ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .build();
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            SessionRuntime sessions = runtime.sessionRuntime();
            SessionId first = sessions.sessionService().open(SessionSpec.of(assistant)).id();
            SessionId second = sessions.sessionService().open(SessionSpec.of(assistant)).id();

            sessions.turnService().ask(first, "Hello?");
            sessions.turnService().ask(second, "Hello?");

            assertThat(List.of(first, second)).allSatisfy(id -> {
                assertThat(sessions.sessionService().findSession(id).orElseThrow().metadata()).doesNotContainKey(EarlierRuntimeMigration.MIGRATED_AT);
                assertThat(sessions.sessionService().getMessages(id)).hasSize(2);
            });
        }
    }
}
