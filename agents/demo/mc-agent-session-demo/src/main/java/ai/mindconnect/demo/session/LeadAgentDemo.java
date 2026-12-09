package ai.mindconnect.demo.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A lead agent and its sub-agents: the lead works out a plan, hands the parts to a copywriter and a
 * translator ({@code run_agent}), checks the copywriter's text with a tool only the lead has
 * ({@code house_rule_violations}) and asks for rework while the check finds something
 * ({@code send_to_agent}). The house rules
 * live in that tool and nowhere in an agent's instructions, so the lead cannot pass them on in the
 * first hand-out, and the copywriter's first text breaks at least one of them. The copywriter tells the
 * lead which angle it chose while it works ({@code send_to_parent}).
 *
 * <p>Everything printed comes from one listener of the lead's session, which hears its sub-agents'
 * sessions too ({@code listen(session, …)}): the plan, each hand-out, the sub-agent's
 * message, each result, each check, the rework request and the final result.
 *
 * <p>Each {@code run_agent} call opens a new session for the sub-agent under a name the lead gives
 * ({@code copywriter-1}); the answer comes under a line {@code [sub-agent session <name>]}. A rework request goes with
 * {@code send_to_agent} into that same session: the copywriter still has its earlier text, so the
 * lead says only what the check found (the marked step in the lead's instructions). A message a
 * sub-agent sends with {@code send_to_parent} is a turn of its own for the lead, which starts once the
 * lead's turn on the task has ended: it is printed as a second lead turn, which only acknowledges it.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.LeadAgentDemo}
 */
public final class LeadAgentDemo {

    private LeadAgentDemo() {
    }

    @ToolMethod(name = "house_rule_violations", description = "Checks an English product text against the house rules. Lists every rule the text breaks; "
            + "'none' when it keeps them all.")
    static String houseRuleViolations(@ToolParameter("the English product text, exactly as written") String text) {
        List<String> broken = new ArrayList<>();
        String[] lines = text.strip().split("\\R");
        int words = text.strip().split("\\s+").length;
        if (words > 25) {
            broken.add("it has " + words + " words; at most 25 are allowed");
        }
        if (!lines[lines.length - 1].strip().equals("Made in Bremen.")) {
            broken.add("its last line must be exactly \"Made in Bremen.\"");
        }
        return broken.isEmpty() ? "none" : String.join("; ", broken);
    }

    public static void main(String[] args) {
        AgentDefinition copywriter = AgentDefinition.builder()
                .name("copywriter")
                .description("Writes short English product texts.")
                .instructions("You write short English product texts from what you are given. Before your first text, tell "
                        + "the lead in one sentence with send_to_parent which angle you chose; not again for a "
                        + "rework. Then answer with the text only.")
                .model("gpt-6-luna")
                .build();
        AgentDefinition translator = AgentDefinition.builder()
                .name("translator")
                .description("Translates English texts into German.")
                .instructions("You translate the text you are given into German. Answer with the translation only.")
                .model("gpt-6-luna")
                .build();
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Plans the work and has it done by sub-agents.")
                .instructions("""
                        You lead a small team: the sub-agents copywriter and translator. You write no text yourself.
                        For a task:
                        1. Start your answer with "PLAN:" and the steps, one per line.
                        2. Hand the English text to the copywriter with run_agent and session "copywriter-1".
                        3. Check the copywriter's text with house_rule_violations. Write "CHECK:" and what it says.
                        4. REWORK STEP: while the check finds something, call send_to_agent with session
                           "copywriter-1". The copywriter still has its earlier text, so do not repeat it: say only
                           what the check found. Then check the new text as in step 3.
                        5. Once the check says none, hand the English text to the translator with run_agent and
                           session "translator-1".
                        6. Answer with "FINAL:", the English and the German text.
                        For a message from a sub-agent: answer with the one word "Noted."; do not plan or hand out again.
                        """)
                .model("gpt-6-luna")
                .tools("house_rule_violations")
                .subAgents("copywriter", "translator")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(copywriter)
                .agent(translator)
                // Offered only to the agent that names it: the lead.
                .tool(MethodTool.of(LeadAgentDemo::houseRuleViolations))
                .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(lead));
            Map<SessionId, String> roleBySession = new ConcurrentHashMap<>(Map.of(session.id(), "lead"));
            Map<TurnId, Integer> leadTurns = new ConcurrentHashMap<>();
            CompletableFuture<SessionStatus> idle = new CompletableFuture<>();
            try (Subscription subscription = runtime.sessionService().listen(session.id(), new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    boolean fromLead = event.sessionId().equals(session.id());
                    if (fromLead) {
                        event.turnId().filter(turnId -> !leadTurns.containsKey(turnId)).ifPresent(turnId -> {
                            leadTurns.put(turnId, leadTurns.size() + 1);
                            System.out.printf("%n[lead's turn %d: %s]%n", leadTurns.get(turnId),
                                    leadTurns.size() == 1 ? "the task" : "a message a sub-agent sent while it worked");
                        });
                    }
                    switch (event.event()) {
                        case SessionStreamEvent.SubAgentStarted started -> roleBySession.put(event.sessionId(),
                                "sub-agent " + started.agentName() + " (session " + runtime.sessionService()
                                        .findSession(event.sessionId()).orElseThrow()
                                        .subAgentSessionName().orElseThrow() + ")");
                        case TurnStreamEvent.ToolCallStarted call when fromLead && call.toolName().equals("run_agent") ->
                                System.out.printf("%n[hand-out] lead -> sub-agent %s (new session %s): %s%n",
                                        call.arguments().get("name"), call.arguments().getOrDefault("session", "unnamed"),
                                        call.arguments().get("message"));
                        case TurnStreamEvent.ToolCallStarted call when fromLead && call.toolName().equals("send_to_agent") ->
                                System.out.printf("%n[rework request] lead -> sub-agent session %s (same session): %s%n",
                                        call.arguments().get("session"), call.arguments().get("message"));
                        case TurnStreamEvent.ToolCallResult result when fromLead
                                && result.toolName().equals("house_rule_violations") ->
                                System.out.printf("%n[check] house rules broken: %s%n", result.result());
                        case TurnStreamEvent.ToolCallStarted call when call.toolName().equals("send_to_parent") ->
                                System.out.printf("%n[message while working] %s -> lead: %s%n",
                                        roleBySession.getOrDefault(event.sessionId(), "sub-agent"),
                                        call.arguments().get("message"));
                        case SessionStreamEvent.SubAgentDone done ->
                                System.out.printf("%n[result] %s: %s%n", roleBySession.getOrDefault(event.sessionId(),
                                        "sub-agent " + done.agentName()), done.text());
                        default -> { }
                    }
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT && delta.sessionId().equals(session.id())) {
                        System.out.print(delta.text());
                    }
                }

                @Override
                public void ended(Turn turn) {
                    if (turn.sessionId().equals(session.id())) {
                        System.out.printf("%n[lead's turn %d %s]%n", leadTurns.get(turn.id()), turn.status());
                    }
                }

                // The status is of the whole tree: idle is once nothing works in it any more.
                @Override
                public void session(SessionLifecycleEvent event) {
                    if (event instanceof SessionLifecycleEvent.StatusChanged changed
                            && changed.status() == SessionStatus.IDLE) {
                        idle.complete(changed.status());
                    }
                }
            })) {
                String task = "Write a product text for our steel thermos bottle 'Polar' (keeps drinks hot for "
                        + "12 hours, 0.5 litres, dishwasher-safe) and a German version of it.";
                System.out.println("> " + task);
                runtime.turnService().run(TurnRequest.text(session.id(), task));
                // A sub-agent's message is a turn of its own for the lead: it follows the one above.
                System.out.printf("%n[session %s]%n", idle.join());
            }
        }
    }
}
