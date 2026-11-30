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
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;

/**
 * Two stored agents, one the other's sub-agent: the lead names the researcher in {@code withSubAgents}
 * and hands questions about the company Nordlicht to it with {@code run_agent}; the researcher alone has
 * the company archive. The lead's instructions, not the user's words, decide how: a history question on
 * its own is handed over and waited for; one that comes with other questions goes to the researcher in the
 * background ({@code "background": true}) while the lead answers the rest, and the researcher's answer
 * arrives in the lead's session later as a message of its own. The program waits for that with
 * {@code awaitIdle}.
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

    /** The archive the researcher alone works with: the entries that share a word with the query. */
    private static final Tool ARCHIVE_SEARCH = Tool.of("archive_search", "Searches the archive of the company Nordlicht.",
            Schema.object().prop("query", Schema.string().description("a few keywords")).require("query"),
            arguments -> {
                List<String> words = Arrays.stream(((String) arguments.get("query")).toLowerCase(Locale.ROOT)
                        .split("\\W+")).filter(word -> word.length() > 2).toList();
                String hits = ARCHIVE.stream().filter(entry -> words.stream()
                        .anyMatch(entry.toLowerCase(Locale.ROOT)::contains)).collect(Collectors.joining("\n"));
                return hits.isEmpty() ? "No entry matches." : hits;
            });

    private ManagedSubAgentDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(Files.createTempDirectory("managed-sub-agent-demo"))
                .registryTool(ARCHIVE_SEARCH)
                .build()) {
            runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.of("researcher",
                    "Looks things up in the archive of the company Nordlicht.",
                    "Search the archive with a few keywords, then answer in one sentence from what it returns.")
                    .withTool("archive_search")));
            ManagedAgent lead = runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.of("lead",
                    "Answers questions about the company Nordlicht.",
                    "You have no archive: hand every question about Nordlicht to the researcher with run_agent, "
                            + "without a session name. A Nordlicht question on its own: wait for the answer. A Nordlicht "
                            + "question that comes with other questions: start the researcher with background: true, "
                            + "answer the other questions at once, and pass the researcher's answer on when it arrives. "
                            + "Answer in one sentence.")
                    .withSubAgents(List.of("researcher"))));

            SessionRuntime sessions = runtime.sessionRuntime();
            ManagedSession managed = runtime.sessionManagement().open(SessionSpec.of(UserId.of("ada")), lead.id());
            Session session = sessions.session(managed.id());
            Map<SessionId, String> labels = new ConcurrentHashMap<>();
            try (Subscription events = sessions.sessionService().subscribeIncludingChildSessions(session.id(), event -> {
                // A sub-agent's session, in the foreground or the background, names its agent and its session.
                String who = labels.computeIfAbsent(event.sessionId(), id -> labelOf(sessions.session(id)));
                switch (event.typed()) {
                    case TurnStreamEvent.ToolCallStarted call ->
                            System.out.println("  [" + who + "] calls " + call.toolName() + " " + call.arguments());
                    case TurnStreamEvent.MessageWritten written when written.message().text().startsWith("[sub-agent") ->
                            System.out.println("  [" + who + "] receives: " + written.message().text().replace("\n\n", " "));
                    case SessionStreamEvent.Done done ->
                            System.out.println("  [" + who + "] answers: " + done.text());
                    default -> { }
                }
            })) {
                String alone = "When was Nordlicht founded, and by whom?";
                System.out.println("> " + alone);
                sessions.ask(session, alone);

                String withOther = "What was Nordlicht's first product, and how many sold in its first year? "
                        + "And what is 17 times 23?";
                System.out.println("> " + withOther);
                sessions.start(session, withOther);
                System.out.println("[session " + sessions.awaitIdle(session.id(), Duration.ofMinutes(2)) + "]");
            }
        }
    }

    private static String labelOf(Session session) {
        Object name = session.metadata().get(Session.SUB_AGENT_SESSION_NAME);
        return session.agent().name() + (name == null ? "" : " (session " + name + ")");
    }
}
