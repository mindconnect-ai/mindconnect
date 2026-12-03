package ai.mindconnect.demo.session;

import java.time.Duration;

import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent.ApprovalRequested;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * An approval a sub-agent in the background asks for, heard and answered on the lead's session: a
 * session's events include the approvals of every session beneath it. The lead hands a restart to
 * an operator with {@code "background": true} and its turn ends; the operator's
 * {@code restart_service} needs approval. The program hears the request on the lead's stream,
 * waits with {@code TurnService.awaitIdle} until the session tree stops working, answers each open
 * interruption with {@code runtime.answer(interruption.turnId(), …)} — the interruption names the
 * operator's turn — and waits again, until the operator's result has arrived at the lead and the
 * session is idle. An approval nobody answers is rejected after the
 * time limit set here.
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

    public static void main(String[] args) throws InterruptedException {
        AgentDefinition operator = AgentDefinition.of("operator", "Operates the production server.",
                "You restart services with restart_service and answer in one sentence.")
                .withTools("restart_service");
        AgentDefinition lead = AgentDefinition.of("lead", "Answers the user and has operations done.",
                """
                You answer the user. Work on the server goes to the sub-agent operator: start it with run_agent
                and "background": true, and tell the user it is under way. When a message
                "[sub-agent session ...]" arrives, report it to the user in one sentence.
                """)
                .withSubAgents("operator");

        // Whether a whole session tree has come to rest is a host's question: the TurnService of this registry answers it.
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .registry(registry)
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

            Session session = runtime.open(SessionSpec.of(lead));
            try (Subscription subscription = runtime.listen(session.id(), event -> {
                boolean fromLead = event.sessionId().equals(session.id());
                switch (event.event()) {
                    case ApprovalRequested request -> System.out.printf("%n[approval asked in session %s] %s %s%n",
                            request.originSessionId(), request.toolName(), request.arguments());
                    case SessionStreamEvent.ApprovalResolved resolved ->
                            System.out.printf("[approval %s]%n", resolved.resolution());
                    case TurnStreamEvent.ToolCallResult result when !fromLead ->
                            System.out.printf("[operator's %s] %s%n", result.toolName(), result.result());
                    case TurnStreamEvent.TextDelta delta when fromLead -> System.out.print(delta.text());
                    case SessionStreamEvent.Done done when fromLead && event.turnId().isPresent() ->
                            System.out.printf("%n[lead's turn %s]%n", done.status());
                    default -> { }
                }
            })) {
                String task = "Please restart the billing service.";
                System.out.println("> " + task);
                runtime.run(TurnRequest.text(session.id(), task));
                // The operator works on in the background; its result arrives as a second lead turn.
                TurnService turnService = registry.get(TurnService.class);
                SessionStatus status;
                while ((status = turnService.awaitIdle(session.id(), Duration.ofMinutes(1))) == SessionStatus.NEEDS_ANSWER) {
                    for (Interruption open : turnService.openInterruptions(session.id())) {
                        runtime.answer(open.turnId(), InterruptionAnswer.approve(open.id()));
                        System.out.println("[approved]");
                    }
                }
                System.out.printf("[session %s]%n", status);
            }
        }
    }
}
