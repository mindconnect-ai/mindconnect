package ai.mindconnect.demo.session;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.adapter.annotation.MethodTool;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent.ApprovalRequested;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An approval a sub-agent in the background asks for, heard and answered on the lead's session: a
 * session's events include the approvals of every session beneath it. The lead hands a restart to
 * an operator with {@code "background": true} and its turn ends; the operator's
 * {@code restart_service} needs approval. The program hears the request on the lead's stream,
 * approves it with the turn and call the event names, and prints the operator's result as it
 * arrives at the lead. An approval nobody answers is rejected after the time limit set here.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.BackgroundApprovalDemo}
 */
public final class BackgroundApprovalDemo {

    private BackgroundApprovalDemo() {
    }

    @ToolMethod("Restarts a service on the production server.")
    static String restartService(@ToolParameter("the name of the service") String service) {
        return "Service '" + service + "' restarted, healthy after 4 seconds.";
    }

    public static void main(String[] args) throws InterruptedException {
        AgentDefinition operator = AgentDefinition.of("operator", "Operates the production server.",
                "You restart services with restart_service and answer in one sentence.")
                .withTool("restart_service");
        AgentDefinition lead = AgentDefinition.of("lead", "Answers the user and has operations done.",
                """
                You answer the user. Work on the server goes to the sub-agent operator: start it with run_agent
                and "background": true, and tell the user it is under way. When a message
                "[sub-agent session ...]" arrives, report it to the user in one sentence.
                """)
                .withSubAgents(List.of("operator"));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .subAgent(operator)
                .tool(MethodTool.of(BackgroundApprovalDemo::restartService))
                .permissionRule(PermissionRule.ask("restart_service"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, Duration.ofMinutes(10))
                .build()) {

            Session session = runtime.openSession(lead);
            Map<TurnId, Boolean> leadTurnsEnded = new ConcurrentHashMap<>();
            try (Subscription events = runtime.sessionService().subscribeIncludingChildSessions(session.id(), event -> {
                boolean fromLead = event.sessionId().equals(session.id());
                switch (event.typed()) {
                    case ApprovalRequested request -> {
                        System.out.printf("%n[approval asked in session %s] %s %s%n", request.originSessionId(),
                                request.toolName(), request.arguments());
                        runtime.turnService().resume(TurnId.of(request.turnId()),
                                List.of(InterruptionAnswer.approve(request.callId())));
                        System.out.println("[approved]");
                    }
                    case SessionStreamEvent.ApprovalResolved resolved ->
                            System.out.printf("[approval %s]%n", resolved.resolution());
                    case TurnStreamEvent.ToolCallResult result when !fromLead ->
                            System.out.printf("[operator's %s] %s%n", result.toolName(), result.result());
                    case TurnStreamEvent.TextDelta delta when fromLead -> System.out.print(delta.text());
                    case SessionStreamEvent.Done done when fromLead && event.turnId() != null -> {
                        leadTurnsEnded.put(event.turnId(), true);
                        System.out.printf("%n[lead's turn %s]%n", done.status());
                    }
                    default -> { }
                }
            })) {
                String task = "Please restart the billing service.";
                System.out.println("> " + task);
                runtime.start(session, task);
                // The operator's result arrives as a second lead turn; wait for it to end, a minute at most.
                long deadline = System.currentTimeMillis() + 60_000;
                while (leadTurnsEnded.size() < 2 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(100);
                }
            }
        }
    }
}
