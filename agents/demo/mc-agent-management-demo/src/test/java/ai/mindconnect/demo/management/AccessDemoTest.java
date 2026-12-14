package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Scope;

/**
 * What {@link AccessDemo} claims, with a model the test speaks for: ben neither finds nor lists anna's
 * session, sam reads it and may not rename it, carol reads it, may not ask in it and deletes it — and the
 * one question asked is anna's.
 */
class AccessDemoTest {

    @TempDir
    Path data;

    @Test
    void a_user_sees_no_other_users_session_support_reads_it_and_the_admin_reads_and_deletes_but_does_not_write() {
        ScriptedModel model = new ScriptedModel().alwaysAnswer("It keeps drinks hot or cold.");
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .plugin(AccessDemo.supportTeam()).build()) {
            var annas = AccessDemo.run(runtime);

            assertThat(runtime.in(Scope.system(AccessDemo.ACME)).openExistingSession(annas)).as("deleted").isEmpty();
        } finally {
            System.setOut(out);
        }
        assertThat(printed.toString(StandardCharsets.UTF_8))
                .contains("anna asks: It keeps drinks hot or cold.")
                .contains("ben finds anna's session: false")
                .contains("ben lists 0 sessions")
                .contains("sam reads ")
                .contains("sam may not rename it: sam in acme [support] may not write")
                .contains("carol reads ")
                .contains("carol may not ask in it: carol in acme [namespace-manager, namespace-overseer] may not write")
                .contains("anna finds her session after carol deleted it: false")
                .doesNotContain("sam reads 0 messages").doesNotContain("carol reads 0 messages");
    }
}
