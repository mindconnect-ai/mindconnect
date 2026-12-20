package ai.mindconnect.demo.session;

import java.util.List;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;

/**
 * A session and a turn that outlive their runtime, without a database: {@code dataDirectory(path)}
 * keeps the sessions in files under a data directory, {@code FileTaskQueuePlugin} the turns beside them. The first
 * runtime talks and is closed; a second one over the same directory — as after a restart of the program —
 * continues the session by its id and remembers the first exchange. Then a turn stops to ask whether it may
 * deploy, the runtime is closed while it waits, and a third runtime finds the turn by its id, approves and finishes it.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.RestartDemo}
 */
public final class RestartDemo {

    private RestartDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path dataDirectory = Files.createTempDirectory("restart-demo");
        AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Remembers the conversation and deploys.")
            .withInstructions("You are a helpful assistant. When asked to deploy, call the deploy tool. Answer in one short sentence.")
            .withTools("deploy");

        SessionId sessionId;
        TurnId waitingTurn;
        try (SessionRuntime runtime = runtimeOver(dataDirectory);
             SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
            sessionId = session.sessionId();
            String introduction = "My name is Ada and my favourite colour is teal.";
            System.out.println("> " + introduction + "\n" + session.ask(introduction));
        }

        System.out.println("--- the runtime is closed; a new one reads " + dataDirectory + " ---");

        try (SessionRuntime runtime = runtimeOver(dataDirectory);
             SessionHandle session = runtime.openExistingSession(sessionId).orElseThrow()) {
            String question = "What is my name and my favourite colour?";
            System.out.println("> " + question + "\n" + session.ask(question));

            // Part two: a turn that waits for an approval when the runtime closes.
            String request = "Deploy version 1.2 to staging.";
            Turn waiting = session.run(SessionTurnRequest.text(request));
            System.out.println("> " + request);
            if (!waiting.waitsForAnswer()) {
                System.out.println("The model did not ask to deploy: " + waiting.text());
                return;
            }
            Interruption asked = waiting.interruptions().getFirst();
            System.out.println("[waits for an approval of " + asked.call().toolName() + " " + asked.runsWith() + "]");
            waitingTurn = waiting.id();
        }

        System.out.println("--- the runtime is closed while the turn waits; a new one finds it by its id ---");

        try (SessionRuntime runtime = runtimeOver(dataDirectory);
             SessionHandle session = runtime.openExistingSession(sessionId).orElseThrow()) {
            Turn open = session.findTurn(waitingTurn).orElseThrow().getTurn();
            System.out.println("[found turn " + open.id().value() + ", " + open.status() + "; approving]");
            Turn ended = session.resume(List.of(InterruptionAnswer.approve(open.interruptions().getFirst().id())));
            System.out.println(ended.text() + "\n[" + ended.status() + "]");
        }
    }

    private static SessionRuntime runtimeOver(Path dataDirectory) {
        return new SessionRuntimeBuilder()
            .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
            .tool(Tool.of("deploy", "Deploys a version of the application to an environment.", Schema.object()
                    .prop("version", Schema.string().description("The version, such as 1.2"))
                    .prop("environment", Schema.string().description("staging or production"))
                    .require("version", "environment"),
                arguments -> "Deployed " + arguments.get("version") + " to " + arguments.get("environment") + "."))
            // Every deploy waits for a person's approval: the turn stops and asks.
            .permissionRule(PermissionRule.ask("deploy"))
            // Sessions and their messages on files under the directory: they survive a restart.
            .dataDirectory(dataDirectory)
            // The turns' tasks on files too (by default in memory), so a waiting turn survives a restart.
            .plugin(new FileTaskQueuePlugin())
            .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
            .build();
    }
}
