package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;

/**
 * A session and a turn that outlive their runtime, without a database: {@code FileSessionRepositoryPlugin}
 * keeps the sessions in files under a data directory, {@code FileTaskQueuePlugin} the turns. The first
 * runtime talks and is closed; a second one over the same directory — as after a restart of the program —
 * resumes the session by its id and remembers the first exchange. Then a turn stops to ask whether it may
 * deploy, the runtime is closed while it waits, and a third runtime finds the turn, approves and finishes it.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.RestartDemo}
 */
public final class RestartDemo {

    private RestartDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path dataDirectory = Files.createTempDirectory("restart-demo");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Remembers the conversation and deploys.",
                "You are a helpful assistant. When asked to deploy, call the deploy tool. Answer in one short sentence.")
                .withTools(List.of("deploy"));

        SessionId sessionId;
        try (SessionRuntime runtime = runtimeOver(dataDirectory)) {
            Session session = runtime.openSession(assistant);
            sessionId = session.id();
            String introduction = "My name is Ada and my favourite colour is teal.";
            System.out.println("> " + introduction + "\n" + runtime.ask(session.id(), introduction));
        }

        System.out.println("--- the runtime is closed; a new one reads " + dataDirectory + " ---");

        try (SessionRuntime runtime = runtimeOver(dataDirectory)) {
            Session session = runtime.session(sessionId);
            String question = "What is my name and my favourite colour?";
            System.out.println("> " + question + "\n" + runtime.ask(session.id(), question));

            // Part two: a turn that waits for an approval when the runtime closes.
            String request = "Deploy version 1.2 to staging.";
            Turn waiting = runtime.start(session.id(), request);
            System.out.println("> " + request);
            if (!waiting.waitsForAnswer()) {
                System.out.println("The model did not ask to deploy: " + waiting.outcome().orElseThrow().text());
                return;
            }
            Interruption asked = waiting.interruptions().getFirst();
            System.out.println("[waits for an approval of " + asked.call().toolName() + " " + asked.call().arguments() + "]");
        }

        System.out.println("--- the runtime is closed while the turn waits; a new one finds it ---");

        try (SessionRuntime runtime = runtimeOver(dataDirectory)) {
            Session session = runtime.session(sessionId);
            Turn open = runtime.unfinishedTurn(session.id()).orElseThrow();
            System.out.println("[found turn " + open.id().value() + ", " + open.status() + "; approving]");
            Turn ended = runtime.resume(open.id(), InterruptionAnswer.approve(open.interruptions().getFirst().id()));
            System.out.println(ended.outcome().orElseThrow().text() + "\n[" + ended.status() + "]");
        }
    }

    private static SessionRuntime runtimeOver(Path dataDirectory) {
        return new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .tool(Tool.of("deploy", "Deploys a version of the application to an environment.", Schema.object()
                                .prop("version", Schema.string().description("The version, such as 1.2"))
                                .prop("environment", Schema.string().description("staging or production"))
                                .require("version", "environment"),
                        arguments -> "Deployed " + arguments.get("version") + " to " + arguments.get("environment") + "."))
                // Every deploy waits for a person's approval: the turn stops and asks.
                .permissionRule(PermissionRule.ask("deploy"))
                // Sessions and their messages on files, and the turns' tasks: both survive a restart.
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileTaskQueuePlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, dataDirectory)
                .build();
    }
}
