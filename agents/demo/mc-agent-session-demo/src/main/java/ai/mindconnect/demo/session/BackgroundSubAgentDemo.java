package ai.mindconnect.demo.session;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A sub-agent in the background: the lead starts a slow researcher with {@code run_agent} and
 * {@code "background": true}, the call returns at once, and the lead answers the user's other
 * question in the same turn. When the researcher is done, its answer arrives in the lead's
 * session under the line {@code [sub-agent session <name>]}, the name the lead gave the session —
 * a turn of its own for the lead,
 * since the first has ended by then — and the lead reports the research.
 *
 * <p>The researcher's only tool, {@code archive_search}, takes ten seconds, so the order is plain:
 * the hand-out, the lead's answer to the other question and its first turn's end, then the
 * researcher's result and the lead's second turn.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.BackgroundSubAgentDemo}
 */
public final class BackgroundSubAgentDemo {

    private BackgroundSubAgentDemo() {
    }

    @ToolMethod(name = "archive_search", description = "Searches the company archive for a topic. Slow: takes about ten seconds.")
    static String archiveSearch(@ToolParameter("the topic to search for") String topic) {
        try {
            Thread.sleep(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "The search was cancelled.";
        }
        return "Archive on '" + topic + "': founded 1952 in Bremen as a tin smithy; first thermos bottle 1961; "
                + "the 'Polar' line since 2004, 1.2 million sold.";
    }

    public static void main(String[] args) {
        AgentDefinition researcher = AgentDefinition.of("researcher", "gpt-6-luna")
                .withDescription("Researches the company archive. Slow.")
                .withInstructions("You research with archive_search and answer in two sentences.")
                .withTools("archive_search");
        AgentDefinition lead = AgentDefinition.of("lead", "gpt-6-luna")
                .withDescription("Answers the user and has research done.")
                .withInstructions("""
                        You answer the user. Research about the company goes to the sub-agent researcher, which is slow:
                        start it with run_agent and "background": true, then answer whatever else the user asked at once,
                        in the same turn. When a message "[sub-agent session ...]" arrives with the research, report it to
                        the user in two sentences.
                        """)
                .withSubAgents("researcher");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .agent(researcher)
                // Offered only to the agent that names it: the researcher.
                .tool(MethodTool.of(BackgroundSubAgentDemo::archiveSearch))
                .build();
             SessionHandle session = runtime.openSession(SessionSpec.of(lead))) {
            Map<TurnId, Integer> leadTurns = new ConcurrentHashMap<>();
            long start = System.currentTimeMillis();
            CompletableFuture<SessionStatus> idle = new CompletableFuture<>();
            session.listen(new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    boolean fromLead = event.sessionId().equals(session.getSessionId());
                    if (fromLead) {
                        event.turnId().filter(turnId -> !leadTurns.containsKey(turnId)).ifPresent(turnId -> {
                            leadTurns.put(turnId, leadTurns.size() + 1);
                            System.out.printf("%n%s [lead's turn %d begins]%n", at(), leadTurns.get(turnId));
                        });
                    }
                    switch (event.event()) {
                        case TurnStreamEvent.ToolCallStarted call when fromLead && call.toolName().equals("run_agent") ->
                                System.out.printf("%n%s [hand-out] lead -> %s, background=%s: %s%n", at(),
                                        call.arguments().get("name"), call.arguments().get("background"),
                                        call.arguments().get("message"));
                        case TurnStreamEvent.ToolCallResult result when fromLead && result.toolName().equals("run_agent") ->
                                System.out.printf("%n%s [run_agent returned at once] %s%n", at(), result.result());
                        case TurnStreamEvent.ToolCallStarted call when !fromLead ->
                                System.out.printf("%n%s [researcher calls %s]%n", at(), call.toolName());
                        default -> { }
                    }
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT && delta.sessionId().equals(session.getSessionId())) {
                        System.out.print(delta.text());
                    }
                }

                // Told for every turn of the tree: the researcher's in the background as well as the lead's.
                @Override
                public void ended(Turn turn) {
                    if (turn.sessionId().equals(session.getSessionId())) {
                        System.out.printf("%n%s [lead's turn %d %s]%n", at(), leadTurns.get(turn.id()), turn.status());
                    } else {
                        System.out.printf("%n%s [researcher's turn %s, session %s]%n", at(), turn.status(),
                                subAgentSessionName(session, turn.sessionId()));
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

                private String at() {
                    return String.format("%5.1fs", (System.currentTimeMillis() - start) / 1000.0);
                }
            });
            String task = "Find out in our archive how the company started. Meanwhile: what is 17 times 23?";
            System.out.println("> " + task);
            session.run(SessionTurnRequest.text(task));
            // The research arrives as a second lead turn: idle is once that one has ended too.
            System.out.printf("%n[session %s]%n", idle.join());
        }
    }

    /** The name the lead knows the sub-agent session {@code sessionId} by, such as {@code researcher-1}. */
    private static String subAgentSessionName(SessionHandle session, SessionId sessionId) {
        return session.getSubAgentSessions().stream().filter(sub -> sub.id().equals(sessionId)).findFirst()
                .flatMap(Session::subAgentSessionName).orElseThrow();
    }
}
