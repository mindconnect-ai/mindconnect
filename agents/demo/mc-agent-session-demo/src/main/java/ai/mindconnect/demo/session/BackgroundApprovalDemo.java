package ai.mindconnect.demo.session;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * An approval a sub-agent in the background asks for, heard and answered on the lead's session: a
 * session's listener is told {@code waiting(turn)} for every turn of its tree. The lead hands a
 * restart to an operator with {@code "background": true} and its turn ends; the operator's
 * {@code restart_service} needs approval. No turn of the lead is under way then, and the listener
 * hears the operator's turn wait all the same, and answers it by its id with
 * {@code runtime.turnService().submitResume(turn.id(), …)}. The session's status says the rest: the demo is over
 * when the tree is {@code IDLE} — the operator's result has arrived at the lead and the lead has
 * reported it. An approval nobody answers is rejected after the time limit set here.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.BackgroundApprovalDemo}
 */
public final class BackgroundApprovalDemo {

    private BackgroundApprovalDemo() {
    }

    @ToolMethod(name = "restart_service", description = "Restarts a service on the production server.")
    static String restartService(@ToolParameter("the name of the service") String service) {
        return "Service '" + service + "' restarted, healthy after 4 seconds.";
    }

    public static void main(String[] args) {
        AgentDefinition operator = AgentDefinition.builder()
                .name("operator")
                .description("Operates the production server.")
                .instructions("You restart services with restart_service and answer in one sentence.")
                .model("gpt-6-luna")
                .tools("restart_service")
                .build();
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Answers the user and has operations done.")
                .instructions("""
                        You answer the user. Work on the server goes to the sub-agent operator: start it with run_agent
                        and "background": true, and tell the user it is under way. When a message
                        "[sub-agent session ...]" arrives, report it to the user in one sentence.
                        """)
                .model("gpt-6-luna")
                .subAgents("operator")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(operator)
                .tool(MethodTool.of(BackgroundApprovalDemo::restartService))
                .permissionRule(PermissionRule.ask("restart_service"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, Duration.ofMinutes(10))
                .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(lead));
            CompletableFuture<Void> idle = new CompletableFuture<>();
            try (Subscription subscription = runtime.sessionService().listen(session.id(), new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    if (event.event() instanceof TurnStreamEvent.ToolCallResult result
                            && !event.sessionId().equals(session.id())) {
                        System.out.printf("[operator's %s] %s%n", result.toolName(), result.result());
                    }
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT && delta.sessionId().equals(session.id())) {
                        System.out.print(delta.text());
                    }
                }

                // A turn under no other is the one to answer: the operator's in the background, or the
                // lead's own, which also lists what a sub-agent it waits for asks.
                @Override
                public void waiting(Turn turn) {
                    if (turn.parentId().isPresent()) {
                        return;
                    }
                    for (Interruption asked : turn.interruptions()) {
                        System.out.printf("%n[approval asked in session %s] %s %s%n", asked.sessionId(),
                                asked.call().toolName(), asked.runsWith());
                    }
                    runtime.turnService().submitResume(turn.id(), turn.interruptions().stream()
                            .map(asked -> InterruptionAnswer.approve(asked.id())).toList());
                    System.out.println("[approved]");
                }

                @Override
                public void ended(Turn turn) {
                    System.out.printf("%n[%s's turn %s]%n", turn.agent().name(), turn.status());
                }

                @Override
                public void session(SessionLifecycleEvent event) {
                    if (event instanceof SessionLifecycleEvent.StatusChanged changed) {
                        System.out.printf("[session %s]%n", changed.status());
                        if (changed.status() == SessionStatus.IDLE) {
                            idle.complete(null);
                        }
                    }
                }
            })) {
                String task = "Please restart the billing service.";
                System.out.println("> " + task);
                runtime.turnService().run(TurnRequest.text(session.id(), task));
                // The operator works on in the background; its result arrives as a second lead turn.
                idle.join();
            }
        }
    }
}
