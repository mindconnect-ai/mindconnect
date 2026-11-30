package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * A session that follows its stored agent. The agent is stored with {@code AgentManagement.create}, and
 * the session is opened on it by id ({@code SessionManagement.open(spec, agentId)}) instead of on a copy
 * of its definition. Then the stored agent's instructions change — from English to German — and the
 * next question in the same session is answered in German: every turn of the session runs on the
 * agent as it stands when the turn begins, whichever way the turn starts ({@code SessionRuntime.ask}
 * here).
 *
 * <p>Prints the two answers, the first in English, the second in German, and the version of the stored
 * agent before and after the change.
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

        try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(Files.createTempDirectory("stored-agent-demo"))
                .build()) {
            ManagedAgent agent = runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.of(
                    "explainer", "Explains household things.", "Answer in one short sentence, in English.")));
            ManagedSession managed = runtime.sessionManagement().open(SessionSpec.of(ada), agent.id());
            Session session = runtime.sessionRuntime().session(managed.id());

            System.out.println("1. agent version " + agent.version() + ": " + runtime.sessionRuntime().ask(session, question));

            ManagedAgent changed = runtime.agentManagement().update(agent.id(), agent.version(), stored ->
                    stored.withDefinition(AgentDefinition.of("explainer", "Explains household things.",
                            "Answer in one short sentence, in German.")));

            System.out.println("2. agent version " + changed.version() + ", same session: "
                    + runtime.sessionRuntime().ask(session, question));
        }
    }
}
