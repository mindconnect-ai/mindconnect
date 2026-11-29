package ai.mindconnect.demo.session;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * A lead agent and its sub-agents: the lead works out a plan, hands the parts to a copywriter and a
 * translator ({@code run_agent}), checks what comes back against house rules only the lead knows, and
 * asks for rework where a rule is broken. The copywriter tells the lead which angle it chose while it
 * works ({@code send_to_parent}). Everything printed comes from the session's events, the lead's and
 * its sub-agents' ({@code stream(session, true, ...)}): the plan, each hand-out, the sub-agent's
 * message, each result, the check, the rework request and the final result.
 *
 * <p>Each {@code run_agent} call opens a new session for the sub-agent: a rework request is a fresh
 * call that restates the earlier draft (the marked step in the lead's instructions). A message a
 * sub-agent sends with {@code send_to_parent} is a turn of its own for the lead, taken up after the
 * lead's running turn has ended.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.LeadAgentDemo}
 */
public final class LeadAgentDemo {

    private LeadAgentDemo() {
    }

    public static void main(String[] args) throws InterruptedException {
        AgentDefinition copywriter = AgentDefinition.of("copywriter", "Writes short English product texts.",
                "You write short English product texts from the facts you are given. Before you write, tell the "
                        + "lead in one sentence with send_to_parent which angle you chose. Then answer with the "
                        + "text only.");
        AgentDefinition translator = AgentDefinition.of("translator", "Translates English texts into German.",
                "You translate the text you are given into German. Answer with the translation only.");
        AgentDefinition lead = AgentDefinition.of("lead", "Plans the work and has it done by sub-agents.",
                """
                You lead a small team: the sub-agents copywriter and translator. You do no writing yourself.
                1. Start your answer with "PLAN:" and the steps, one per line.
                2. Hand each step to its sub-agent with run_agent. Give only the facts of the task: the house
                   rules below are for your check, so leave them out of the first hand-out.
                3. Check each result against the house rules. Write "CHECK:", the sub-agent's name and, rule by
                   rule, kept or broken.
                4. REWORK STEP: where a rule is broken, call run_agent again for the same sub-agent. It starts
                   without memory of the earlier call, so put into the message its earlier result word for word
                   and which rule to fix. Check the new result as in step 3.
                5. When every result keeps every rule, answer with "FINAL:" and the English and the German text.

                House rules:
                - An English product text has at most 25 words.
                - An English product text ends with the line "Made in Bremen."
                """)
                .withSubAgent("copywriter", "translator");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(copywriter)
                .agent(translator)
                .build()) {

            Session session = runtime.openSession(lead);
            Map<SessionId, String> roleBySession = new ConcurrentHashMap<>(Map.of(session.id(), "lead"));
            Set<String> handedOut = ConcurrentHashMap.newKeySet();
            try (Subscription events = runtime.sessionService().stream(session.id(), true, event -> {
                boolean fromLead = event.sessionId().equals(session.id());
                switch (event.typed()) {
                    case SessionStreamEvent.SubAgentStarted started ->
                            roleBySession.put(event.sessionId(), "sub-agent " + started.agentName());
                    case TurnStreamEvent.TextDelta delta when fromLead -> System.out.print(delta.text());
                    case TurnStreamEvent.ToolCallStarted call when fromLead && call.toolName().equals("run_agent") -> {
                        String name = String.valueOf(call.arguments().get("name"));
                        System.out.printf("%n[%s] lead -> sub-agent %s: %s%n",
                                handedOut.add(name) ? "hand-out" : "rework request", name, call.arguments().get("message"));
                    }
                    case TurnStreamEvent.ToolCallStarted call when call.toolName().equals("send_to_parent") ->
                            System.out.printf("%n[message while working] %s -> lead: %s%n",
                                    roleBySession.getOrDefault(event.sessionId(), "sub-agent"),
                                    call.arguments().get("message"));
                    case SessionStreamEvent.SubAgentDone done ->
                            System.out.printf("%n[result] sub-agent %s: %s%n", done.agentName(), done.finalText());
                    case SessionStreamEvent.Done done when fromLead ->
                            System.out.printf("%n[lead's turn %s]%n", done.status());
                    default -> { }
                }
            })) {
                String task = "Write a product text for our steel thermos bottle 'Polar' (keeps drinks hot for "
                        + "12 hours, 0.5 litres, dishwasher-safe) and a German version of it.";
                System.out.println("> " + task);
                runtime.start(session, task);
                // A sub-agent's message is a turn of its own for the lead: it follows the one above.
                Optional<Turn> next;
                while ((next = runtime.unfinishedTurn(session)).isPresent()
                        || !runtime.turnService().waitingMessages(session.id()).isEmpty()) {
                    if (next.isPresent()) {
                        runtime.attach(next.get(), event -> { });
                    } else {
                        Thread.sleep(100);
                    }
                }
            }
        }
    }
}
