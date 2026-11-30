package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.service.AskUserTool;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;

/**
 * A user's sessions as a list shows them, each with what it waits for: one is idle, one waits for an
 * approval ({@code NEEDS_APPROVAL}: its tool {@code restart_service} asks before it runs), one waits for
 * the user's input ({@code NEEDS_INPUT}: its agent asked with {@code ask_user}). The program answers the
 * open ones through {@code TurnService.answer} by session — approves the call, answers the question —
 * and the list shows all three idle again.
 *
 * <p>Prints the list (title, status) twice, and between the two what was asked and how it was answered.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.SessionManagementDemo}
 */
public final class SessionManagementDemo {

    /** A tool that changes things, so it asks before it runs. */
    private static final Tool RESTART_SERVICE = Tool.needingApproval(Tool.of("restart_service",
            "Restarts a service.", Schema.object().prop("service", Schema.string()).require("service"),
            arguments -> arguments.get("service") + " restarted."));

    private SessionManagementDemo() {
    }

    public static void main(String[] args) throws IOException {
        UserId ada = UserId.of("ada");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Helps with operations.",
                "Use your tools. Ask the user with ask_user what only the user knows. Answer in one sentence.")
                .withTool("restart_service", "ask_user");

        try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(Files.createTempDirectory("session-management-demo"))
                .registryTool(RESTART_SERVICE, new AskUserTool())
                .build()) {
            String[][] work = {
                    {"Greeting", "Say hello."},
                    {"Billing restart", "Restart the billing service."},
                    {"Birthday note", "Write a birthday note for my colleague; ask me for the name first."}};
            for (String[] each : work) {
                ManagedSession managed = runtime.sessionManagement().open(SessionSpec.of(ada, assistant));
                runtime.sessionManagement().rename(managed.id(), each[0]);
                // Returns when the turn has ended or waits for an answer.
                runtime.sessionRuntime().start(runtime.sessionRuntime().session(managed.id()), each[1]);
            }
            print(runtime, ada);

            TurnService turns = runtime.sessionRuntime().turnService();
            for (ManagedSession managed : runtime.sessionManagement().list(ada)) {
                for (Interruption open : turns.openInterruptions(managed.id())) {
                    if (Interruption.TOOL_APPROVAL.equals(open.kind())) {
                        System.out.println(managed.title() + ": allow " + open.call().toolName() + "? yes");
                        turns.answer(managed.id(), InterruptionAnswer.approve(open.id()));
                    } else {
                        System.out.println(managed.title() + ": " + open.question().orElseThrow() + " Grace");
                        turns.answer(managed.id(), InterruptionAnswer.text(open.id(), "Grace"));
                    }
                }
                runtime.sessionRuntime().awaitIdle(managed.id(), Duration.ofMinutes(1));
            }
            print(runtime, ada);
        }
    }

    private static void print(ManagementRuntime runtime, UserId user) {
        System.out.println("ada's sessions:");
        runtime.sessionManagement().list(user).forEach(managed ->
                System.out.printf("  %-16s %s%n", managed.title(), managed.status()));
    }
}
