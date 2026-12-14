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
        AgentDefinition assistant = AgentDefinition.of("assistant", "any")
                .withDescription("Helps.")
                .withInstructions("You help.");
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(runtime);
            SessionId first = sessions.sessionService().createSession(SessionSpec.of(assistant)).id();
            SessionId second = sessions.sessionService().createSession(SessionSpec.of(assistant)).id();

            sessions.turnService().ask(first, "Hello?");
            sessions.turnService().ask(second, "Hello?");

            assertThat(List.of(first, second)).allSatisfy(id -> {
                assertThat(sessions.sessionService().findSession(id).orElseThrow().metadata()).doesNotContainKey(EarlierRuntimeMigration.MIGRATED_AT);
                assertThat(sessions.sessionService().getMessages(id)).hasSize(2);
            });
        }
    }

    @Test
    void a_runtime_fixed_to_a_scope_with_a_user_migrates_as_the_system() {
        java.util.concurrent.atomic.AtomicReference<ai.mindconnect.agent.scope.Scope> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        ai.mindconnect.plugin.PluginRegistry registry = new ai.mindconnect.plugin.DefaultPluginRegistry();
        ai.mindconnect.agent.scope.Scope annas = ai.mindconnect.agent.scope.Scope.of(
                new ai.mindconnect.agent.scope.Namespace("acme"), ai.mindconnect.agent.UserId.of("anna"));
        ai.mindconnect.plugin.Plugin migration = ai.mindconnect.plugin.Plugin.of("watching-migration", into ->
                into.contribute(ai.mindconnect.agent.migration.Migration.class, new ai.mindconnect.agent.migration.Migration() {
                    @Override
                    public String id() {
                        return "watching";
                    }

                    @Override
                    public String version() {
                        return "99.0.0";
                    }

                    @Override
                    public String migrate() {
                        seen.set(registry.get(ai.mindconnect.agent.scope.ScopeSupplier.class).get());
                        return "watched";
                    }
                }));
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().registry(registry)
                .modelGateway(new ScriptedModel().alwaysAnswer("Answered.")).dataDirectory(data)
                .scope(ai.mindconnect.agent.scope.ScopeSupplier.withHome(annas)).plugin(migration).build()) {
            assertThat(seen.get()).isEqualTo(ai.mindconnect.agent.scope.Scope.system(annas.namespace()).withAttributes(annas.attributes()));
        }
    }
}
