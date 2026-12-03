package ai.mindconnect.demo.session;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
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
        AgentDefinition researcher = AgentDefinition.of("researcher", "Researches the company archive. Slow.",
                "You research with archive_search and answer in two sentences.")
                .withTools("archive_search");
        AgentDefinition lead = AgentDefinition.of("lead", "Answers the user and has research done.",
                """
                You answer the user. Research about the company goes to the sub-agent researcher, which is slow:
                start it with run_agent and "background": true, then answer whatever else the user asked at once,
                in the same turn. When a message "[sub-agent session ...]" arrives with the research, report it to
                the user in two sentences.
                """)
                .withSubAgents("researcher");

        // Whether a whole session tree has come to rest is a host's question: the TurnService of this registry answers it.
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .registry(registry)
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(researcher)
                // Offered only to the agent that names it: the researcher.
                .tool(MethodTool.of(BackgroundSubAgentDemo::archiveSearch))
                .build()) {

            Session session = runtime.open(SessionSpec.of(lead));
            Map<TurnId, Integer> leadTurns = new ConcurrentHashMap<>();
            long start = System.currentTimeMillis();
            try (Subscription subscription = runtime.listen(session.id(), event -> {
                boolean fromLead = event.sessionId().equals(session.id());
                String at = String.format("%5.1fs", (System.currentTimeMillis() - start) / 1000.0);
                if (fromLead) {
                    event.turnId().filter(turnId -> !leadTurns.containsKey(turnId)).ifPresent(turnId -> {
                        leadTurns.put(turnId, leadTurns.size() + 1);
                        System.out.printf("%n%s [lead's turn %d begins]%n", at, leadTurns.get(turnId));
                    });
                }
                switch (event.event()) {
                    case TurnStreamEvent.TextDelta delta when fromLead -> System.out.print(delta.text());
                    case TurnStreamEvent.ToolCallStarted call when fromLead && call.toolName().equals("run_agent") ->
                            System.out.printf("%n%s [hand-out] lead -> %s, background=%s: %s%n", at,
                                    call.arguments().get("name"), call.arguments().get("background"),
                                    call.arguments().get("message"));
                    case TurnStreamEvent.ToolCallResult result when fromLead && result.toolName().equals("run_agent") ->
                            System.out.printf("%n%s [run_agent returned at once] %s%n", at, result.result());
                    case TurnStreamEvent.ToolCallStarted call when !fromLead ->
                            System.out.printf("%n%s [researcher calls %s]%n", at, call.toolName());
                    case SessionStreamEvent.Done done when !fromLead ->
                            System.out.printf("%n%s [researcher's turn %s, session %s]%n", at, done.status(),
                                    runtime.getSession(event.sessionId()).subAgentSessionName().orElseThrow());
                    case SessionStreamEvent.Done done when fromLead -> event.turnId().ifPresent(turnId ->
                            System.out.printf("%n%s [lead's turn %d %s]%n", at, leadTurns.get(turnId), done.status()));
                    default -> { }
                }
            })) {
                String task = "Find out in our archive how the company started. Meanwhile: what is 17 times 23?";
                System.out.println("> " + task);
                runtime.run(TurnRequest.text(session.id(), task));
                // The research arrives as a second lead turn: idle is once that one has ended too.
                System.out.printf("%n[session %s]%n", registry.get(TurnService.class).awaitIdle(session.id(), Duration.ofMinutes(1)));
            }
        }
    }
}
