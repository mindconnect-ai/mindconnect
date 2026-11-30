package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
 * Two stored agents, one the other's sub-agent: the lead names the researcher in
 * {@code withSubAgents}, and a session on the lead hands the research over with {@code run_agent} — the
 * researcher is found by its name among the stored agents. First the lead waits for the answer; then it
 * hands a second question out in the background ({@code "background": true}), answers something else
 * meanwhile, and reports the research in a turn of its own once it arrives. The program waits for that
 * with {@code awaitIdle}.
 *
 * <p>Prints, from the events of the lead's session and the sessions under it, which session did what:
 * {@code [lead]} hands out and answers, {@code [researcher (session …)]} looks things up in the archive
 * and returns its result.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ManagedSubAgentDemo}
 */
public final class ManagedSubAgentDemo {

    /** The archive the researcher alone works with. */
    private static final Tool ARCHIVE_SEARCH = Tool.of("archive_search", "Searches the company archive.",
            Schema.object().prop("query", Schema.string()).require("query"), arguments ->
                    "Founded 1952 in Bremen by Greta Lange as a tin smithy; first thermos bottle 1961.");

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
                    "Looks things up in the company archive.", "Search the archive, then answer in one sentence.")
                    .withTool("archive_search")));
            ManagedAgent lead = runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.of("lead",
                    "Answers questions about the company.", "You have no archive yourself: hand every question "
                            + "about the company's history to the researcher with run_agent, without a session name, "
                            + "so that each hand-out has a session of its own. Answer in one sentence.")
                    .withSubAgents(List.of("researcher"))));

            SessionRuntime sessions = runtime.sessionRuntime();
            ManagedSession managed = runtime.sessionManagement().open(SessionSpec.of(UserId.of("ada")), lead.id());
            Session session = sessions.session(managed.id());
            Map<SessionId, String> roles = new ConcurrentHashMap<>(Map.of(session.id(), "lead"));
            try (Subscription events = sessions.sessionService().subscribeIncludingChildSessions(session.id(), event -> {
                String who = roles.getOrDefault(event.sessionId(), "sub-agent");
                switch (event.typed()) {
                    case SessionStreamEvent.SubAgentStarted started -> roles.put(event.sessionId(),
                            started.agentName() + " (session " + sessions.session(event.sessionId()).metadata()
                                    .get(Session.SUB_AGENT_SESSION_NAME) + ")");
                    case TurnStreamEvent.ToolCallStarted call ->
                            System.out.println("  [" + who + "] calls " + call.toolName() + " " + call.arguments());
                    case TurnStreamEvent.ToolCallFailed failed ->
                            System.out.println("  [" + who + "] " + failed.toolName() + " failed: " + failed.error());
                    case SessionStreamEvent.SubAgentDone done ->
                            System.out.println("  [" + who + "] returns: " + done.finalText());
                    case SessionStreamEvent.Done done when event.sessionId().equals(session.id()) ->
                            System.out.println("  [lead] turn " + done.status() + ": " + done.text());
                    default -> { }
                }
            })) {
                System.out.println("> When was the company founded?");
                sessions.ask(session, "When was the company founded?");

                String both = "Have the researcher find out who founded the company, in the background "
                        + "(background: true). Meanwhile: what is 17 times 23?";
                System.out.println("> " + both);
                sessions.start(session, both);
                System.out.println("[session " + sessions.awaitIdle(session.id(), Duration.ofMinutes(2)) + "]");
            }
        }
    }
}
