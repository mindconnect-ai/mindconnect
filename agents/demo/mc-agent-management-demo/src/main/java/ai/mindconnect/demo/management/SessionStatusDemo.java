package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.AskUserTool;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;

/**
 * A user's sessions as a list shows them, each with what it waits for: one is idle, one waits for an
 * approval ({@code NEEDS_APPROVAL}: its tool {@code restart_service} asks before it runs), one waits for
 * the user's input ({@code NEEDS_INPUT}: its agent asked with {@code ask_user}). The program answers the
 * open ones through {@code TurnService.submitResume} by session — approves the call, answers the question —
 * and the list shows all three idle again.
 *
 * <p>Prints the list (title, status) twice, and between the two what was asked and how it was answered.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.SessionStatusDemo}
 */
public final class SessionStatusDemo {

    /** A tool that changes things, so it asks before it runs. */
    private static final Tool RESTART_SERVICE = Tool.needingApproval(Tool.of("restart_service",
            "Restarts a service.", Schema.object().prop("service", Schema.string()).require("service"),
            arguments -> arguments.get("service") + " restarted."));

    private SessionStatusDemo() {
    }

    public static void main(String[] args) throws IOException {
        UserId ada = UserId.of("ada");
        AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
                .withDescription("Helps with operations.")
                .withInstructions("Use your tools. Ask the user with ask_user only when the task tells you to ask. Answer in one sentence.")
                .withTools("restart_service", "ask_user");

        // What waits in a session, answered by session, is a host's matter: the TurnService of this registry does it.
        PluginRegistry registry = new DefaultPluginRegistry();
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .registry(registry)
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("session-status-demo"))
                .tool(RESTART_SERVICE, new AskUserTool())
                .build()) {
            ManagementRuntime local = runtime.in(Scope.local());
            TurnService turnService = registry.get(TurnService.class);
            record Work(String title, String task) {
            }
            for (Work work : List.of(
                    new Work("Greeting", "Say hello."),
                    new Work("Billing restart", "Restart the billing service."),
                    new Work("Birthday note", "Write a birthday note for my colleague; ask me for the name first."))) {
                ManagedSession managed = local.sessionManagement().createSession(SessionSpec.of(ada, assistant));
                local.sessionManagement().rename(managed.id(), work.title());
                // Returns when the turn has ended or waits for an answer.
                turnService.run(TurnRequest.text(managed.id(), work.task()));
            }
            print(local, ada);

            for (ManagedSession managedSession : local.sessionManagement().getSessions(ada)) {
                for (Interruption open : turnService.getOpenInterruptions(managedSession.id())) {
                    Optional<ToolCall> approval = open.toolApproval();
                    if (approval.isPresent()) {
                        System.out.println(managedSession.title().orElse("") + ": allow " + approval.get().toolName() + "? yes");
                        turnService.submitResume(managedSession.id(), List.of(InterruptionAnswer.approve(open.id())));
                    } else {
                        System.out.println(managedSession.title().orElse("") + ": " + open.question().orElseThrow() + " Grace");
                        turnService.submitResume(managedSession.id(), List.of(InterruptionAnswer.text(open.id(), "Grace")));
                    }
                }
                turnService.awaitIdle(managedSession.id(), Duration.ofMinutes(1));
            }
            print(local, ada);
        }
    }

    private static void print(ManagementRuntime management, UserId user) {
        System.out.println("ada's sessions:");
        management.sessionManagement().getSessions(user).forEach(managed ->
                System.out.printf("  %-16s %s%n", managed.title().orElse(""), managed.status()));
    }
}
