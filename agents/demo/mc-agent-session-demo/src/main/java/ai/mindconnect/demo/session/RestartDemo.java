package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * A session that outlives its runtime: with {@code FileSessionRepositoryPlugin} the runtime keeps its
 * sessions in files under a data directory. The first runtime talks and is closed; a second one over
 * the same directory — as after a restart of the program — resumes the session by its id and
 * remembers the first exchange.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.RestartDemo}
 */
public final class RestartDemo {

    private RestartDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path dataDirectory = Files.createTempDirectory("restart-demo");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Remembers the conversation.",
                "You are a helpful assistant. Answer in one short sentence.");

        SessionId sessionId;
        try (SessionRuntime runtime = runtimeOver(dataDirectory)) {
            Session session = runtime.openSession(assistant);
            sessionId = session.id();
            String introduction = "My name is Ada and my favourite colour is teal.";
            System.out.println("> " + introduction + "\n" + runtime.ask(session, introduction));
        }

        System.out.println("--- the runtime is closed; a new one reads " + dataDirectory + " ---");

        try (SessionRuntime runtime = runtimeOver(dataDirectory)) {
            Session session = runtime.resumeSession(sessionId);
            String question = "What is my name and my favourite colour?";
            System.out.println("> " + question + "\n" + runtime.ask(session, question));
        }
    }

    private static SessionRuntime runtimeOver(Path dataDirectory) {
        return new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .plugin(new FileSessionRepositoryPlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, dataDirectory)
                .build();
    }
}
