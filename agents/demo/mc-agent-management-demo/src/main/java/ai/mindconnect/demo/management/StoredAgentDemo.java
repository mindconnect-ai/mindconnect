package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A session keeps the agent it began with. The agent is stored with {@code AgentManagement.create}, and
 * the session is opened on it by id ({@code SessionManagement.specOn(user, agentId)}): it takes the
 * agent's definition as it is then. Then the stored agent's instructions change — from English to German
 * — and the next question in the same session is still answered in English, while the session now says
 * that its agent changed ({@code SessionAgent.outdated()}). A fork of the session taken up on the agent as
 * it is now ({@code SessionManagement.fork}, then {@code useAgent}) has the history and answers in German.
 *
 * <p>Prints the three answers and what the first session says about its agent.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.StoredAgentDemo}
 */
public final class StoredAgentDemo {

    private StoredAgentDemo() {
    }

    public static void main(String[] args) throws IOException {
        UserId ada = UserId.of("ada");
        String question = "What is a thermos bottle for?";

        try (ManagementRuntime mgmtRuntime = new ManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(Files.createTempDirectory("stored-agent-demo"))
                .build()) {
            ManagedAgent agent = mgmtRuntime.agentManagement().create(ManagedAgent.of(AgentDefinition.builder()
                    .name("explainer")
                    .description("Explains household things.")
                    .instructions("Answer in one short sentence, in English.")
                    .model("gpt-6-luna")
                    .build()));
            SessionId sessionId = mgmtRuntime.sessionManagement().openOn(ada, agent.id()).id();

            System.out.println("1. " + mgmtRuntime.turnService().ask(sessionId, question));

            mgmtRuntime.agentManagement().update(agent.id(), agent.version(), stored ->
                    stored.withDefinition(stored.definition().toBuilder()
                            .instructions("Answer in one short sentence, in German.").build()));

            System.out.println("2. same session: " + mgmtRuntime.turnService().ask(sessionId, question));
            System.out.println("   its agent: " + mgmtRuntime.sessionManagement().getSession(sessionId).agent()
                    .orElseThrow().outdated().map(Enum::name).orElse("current"));
            SessionId fork = mgmtRuntime.sessionManagement().useAgent(
                    mgmtRuntime.sessionManagement().fork(sessionId).id(), agent.id()).id();
            System.out.println("3. new session with the history: " + mgmtRuntime.turnService().ask(fork, question));
        }
    }
}
