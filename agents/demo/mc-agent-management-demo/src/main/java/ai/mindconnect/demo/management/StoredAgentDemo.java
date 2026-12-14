package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;

/**
 * A session keeps the agent it began with. The agent is stored with {@code AgentManagement.create}, and
 * the session is opened on it by name ({@code runtime.in(scope).openSession(agentName)}): it takes the
 * agent's definition as it is then. Then the stored agent's instructions change — from English to German
 * — and the next question in the same session is still answered in English, while the session now says
 * that its agent changed ({@code SessionAgent.outdated()}). A fork of the session taken up on the agent as
 * it is now ({@code ManagedSessionHandle.fork}, then {@code useAgent}) has the history and answers in German.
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

        try (LocalManagementRuntime mgmtRuntime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("stored-agent-demo"))
                .build()) {
            ManagementRuntime inLocal = mgmtRuntime.in(Scope.local().withUser(ada));
            ManagedAgent agent = inLocal.agentManagement().create(ManagedAgent.of(AgentDefinition.of("explainer", "gpt-6-luna")
                    .withDescription("Explains household things.")
                    .withInstructions("Answer in one short sentence, in English.")));
            ManagedSessionHandle session = inLocal.openSession("explainer");

            System.out.println("1. " + session.ask(question));

            inLocal.agentManagement().update(agent.id(), agent.version(), stored ->
                    stored.withDefinition(stored.definition()
                            .withInstructions("Answer in one short sentence, in German.")));

            System.out.println("2. same session: " + session.ask(question));
            System.out.println("   its agent: " + inLocal.sessionManagement().getSession(session.sessionId())
                    .agent().orElseThrow().outdated().map(Enum::name).orElse("current"));
            ManagedSessionHandle fork = session.fork();
            fork.useAgent("explainer");
            System.out.println("3. new session with the history: " + fork.ask(question));
        }
    }
}
