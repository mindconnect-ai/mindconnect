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

/** What {@link GrantsDemo} claims, with a model the test speaks for: helpdesk is support's, writer everybody's. */
class GrantsDemoTest {

    @TempDir
    Path data;

    @Test
    void the_helpdesk_is_listed_and_run_for_the_support_group_only() {
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .modelGateway(new ScriptedModel().alwaysAnswer("Use the reset link.")).dataDirectory(data).build()) {
            GrantsDemo.run(runtime);
        } finally {
            System.setOut(out);
        }
        assertThat(printed.toString(StandardCharsets.UTF_8))
                .contains("sam lists [helpdesk, writer]")
                .contains("sam asks helpdesk: Use the reset link.")
                .contains("ben lists [writer]")
                .contains("ben may not run helpdesk: ");
    }
}
