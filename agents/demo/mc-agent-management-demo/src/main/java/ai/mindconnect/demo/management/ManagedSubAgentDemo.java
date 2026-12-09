package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Two stored agents, one the other's sub-agent: the lead names the researcher in {@code withSubAgents}
 * and hands questions about the company Nordlicht to it with {@code run_agent}; the researcher alone has
 * the company archive. The lead's instructions, not the user's words, decide how: a history question on
 * its own is handed over and waited for; one that comes with other questions goes to the researcher in the
 * background ({@code "background": true}) while the lead answers the rest, and the researcher's answer
 * arrives in the lead's session later as a message of its own. The program waits for that with
 * {@code TurnService.awaitIdle}.
 *
 * <p>Prints, for each session by agent and session name ({@code [lead]},
 * {@code [researcher (session researcher-1)]}), the tools it calls and the answers it gives; then the
 * background answer arriving at the lead, the lead passing it on, and the session idle. The archive's
 * three entries make every answer checkable.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ManagedSubAgentDemo}
 */
public final class ManagedSubAgentDemo {

    private static final List<String> ARCHIVE = List.of(
            "Nordlicht was founded on 12 March 1952 in Bremen by Greta Lange as a tin smithy.",
            "Nordlicht's first product was the vacuum flask Polar, launched in 1961; 40,000 sold in its first year.",
            "Nordlicht moved to Delmenhorst in 1978 and has 310 employees today.");

    private ManagedSubAgentDemo() {
    }

    /** The archive the researcher alone works with: the entries that share a word with the query. */
    @ToolMethod(name = "archive_search", description = "Searches the archive of the company Nordlicht.")
    static String archiveSearch(@ToolParameter("a few keywords") String query) {
        List<String> words = Arrays.stream(query.toLowerCase(Locale.ROOT).split("\\W+"))
                .filter(word -> word.length() > 2).toList();
        String hits = ARCHIVE.stream().filter(entry -> words.stream()
                .anyMatch(entry.toLowerCase(Locale.ROOT)::contains)).collect(Collectors.joining("\n"));
        return hits.isEmpty() ? "No entry matches." : hits;
    }

    public static void main(String[] args) throws IOException {
        // Whether a whole session tree has come to rest is a host's question: the TurnService of this registry answers it.
        PluginRegistry registry = new DefaultPluginRegistry();
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .registry(registry)
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(Files.createTempDirectory("managed-sub-agent-demo"))
                .tool(MethodTool.of(ManagedSubAgentDemo::archiveSearch))
                .build()) {
            runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.builder()
                    .name("researcher")
                    .description("Looks things up in the archive of the company Nordlicht.")
                    .instructions("Search the archive with a few keywords, then answer in one sentence from what it returns.")
                    .model("gpt-6-luna")
                    .tools("archive_search")
                    .build()));
            ManagedAgent lead = runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.builder()
                    .name("lead")
                    .description("Answers questions about the company Nordlicht.")
                    .instructions("You have no archive: hand every question about Nordlicht to the researcher with run_agent, "
                            + "without a session name. A Nordlicht question on its own: wait for the answer. A Nordlicht "
                            + "question that comes with other questions: start the researcher with background: true, "
                            + "answer the other questions at once, and pass the researcher's answer on when it arrives. "
                            + "Answer in one sentence.")
                    .model("gpt-6-luna")
                    .subAgents("researcher")
                    .build()));

            SessionRuntime sessionRuntime = runtime.sessionRuntime();
            SessionId sessionId = runtime.sessionManagement().openOn(UserId.of("ada"), lead.id()).id();
            Map<SessionId, String> labels = new ConcurrentHashMap<>();
            try (Subscription subscription = sessionRuntime.sessionService().listen(sessionId, new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    switch (event.event()) {
                        case TurnStreamEvent.ToolCallStarted call -> System.out.println(
                                "  [" + who(event.sessionId()) + "] calls " + call.toolName() + " " + call.arguments());
                        case TurnStreamEvent.MessageWritten written when written.message().text().startsWith("[sub-agent") ->
                                System.out.println("  [" + who(event.sessionId()) + "] receives: "
                                        + written.message().text().replace("\n\n", " "));
                        default -> { }
                    }
                }

                // Told for every turn of the tree, the researcher's in the background too.
                @Override
                public void ended(Turn turn) {
                    System.out.println("  [" + who(turn.sessionId()) + "] answers: " + turn.text());
                }

                @Override
                public void session(SessionLifecycleEvent event) {
                    // Opened, renamed, status changed: what a list of sessions would show, not this demo.
                }

                // A sub-agent's session, in the foreground or the background, names its agent and its session.
                private String who(SessionId session) {
                    return labels.computeIfAbsent(session, id -> labelOf(sessionRuntime.sessionService().findSession(id).orElseThrow()));
                }
            })) {
                String alone = "When was Nordlicht founded, and by whom?";
                System.out.println("> " + alone);
                sessionRuntime.turnService().ask(sessionId, alone);

                String withOther = "What was Nordlicht's first product, and how many sold in its first year? "
                        + "And what is 17 times 23?";
                System.out.println("> " + withOther);
                sessionRuntime.turnService().run(TurnRequest.text(sessionId, withOther));
                System.out.println("[session " + registry.get(TurnService.class).awaitIdle(sessionId, Duration.ofMinutes(2)) + "]");
            }
        }
    }

    private static String labelOf(Session session) {
        return session.agent().name() + session.subAgentSessionName().map(name -> " (session " + name + ")").orElse("");
    }
}
