package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.scope.Scope;

/**
 * A data directory another runtime holds is found before the command does anything: exit 3, or
 * with {@code --wait} the call goes on once the other one has let go. The other runtime stands in
 * for another process; in one JVM the task queue's lock is what it holds.
 */
@Timeout(60)
class DataDirectoryLockTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel();
    private final ModelSource scripted = (builder, any, turn) -> {
        builder.modelGateway(model);
        return "scripted";
    };

    @Test
    void a_data_directory_held_by_another_runtime_ends_the_call_with_exit_three_before_any_work() {
        CommandRunner mc = new CommandRunner(home, project, scripted);
        try (LocalManagementRuntime holder = new RuntimeOpener(scripted, GlobalOptions.APPROVAL_TIME_LIMIT).open(home, Duration.ZERO, false)) {
            Outcome opened = mc.run("session", "open");

            assertThat(opened.exitCode()).isEqualTo(3);
            assertThat(opened.err()).contains("in use", "--wait");
            assertThat(holder.in(Scope.local()).sessionManagement().getSessions(SessionSpec.LOCAL_USER))
                    .isEmpty();
        }
        assertThat(mc.run("session", "list").exitCode()).isZero();
    }

    @Test
    void with_wait_the_call_goes_on_once_the_other_runtime_has_let_go() throws Exception {
        CommandRunner mc = new CommandRunner(home, project, scripted);
        LocalManagementRuntime holder = new RuntimeOpener(scripted, GlobalOptions.APPROVAL_TIME_LIMIT).open(home, Duration.ZERO, false);
        CompletableFuture<Void> released = CompletableFuture.runAsync(holder::close,
                CompletableFuture.delayedExecutor(700, TimeUnit.MILLISECONDS));

        Outcome opened = mc.run("--wait", "10", "session", "open");

        released.get();
        assertThat(opened.exitCode()).isZero();
        assertThat(mc.run("session", "list").out()).contains(opened.out().strip());
    }
}
