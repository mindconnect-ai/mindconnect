package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A tool that waits for a person: every bash command waits until someone at the console allows it, by
 * the rule given here, and so does {@code file_write}, which changes things and asks where no rule
 * allows it. The listener of {@code submit} prints the turn as it
 * streams; when the turn stops to ask, {@code waiting(turn)} reads {@code y} or {@code n} per call and
 * sets it going again with {@code submitResume(turnId, …)}; {@code ended(turn)} completes the demo's wait.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls), answering at the prompt:
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ApprovalDemo}
 */
public final class ApprovalDemo {

    private ApprovalDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("approval-demo");
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Works in a directory of its own.")
                .instructions("You work in a directory of your own. Use the tools, then answer in one sentence.")
                .model("gpt-6-luna")
                .tools("file_write", "bash")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .builtInTools(BuiltInTools.in(workspace))
                .permissionRule(PermissionRule.ask("bash"))
                .build()) {

            Scanner console = new Scanner(System.in);
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            String task = "Write hello.txt containing 'hello', then use bash to count the characters in it.";
            System.out.println("> " + task);
            CompletableFuture<Turn> over = new CompletableFuture<>();
            runtime.turnService().submit(TurnRequest.text(session.id(), task), new TurnListener() {
                @Override
                public void event(TurnEvent event) {
                    print(event);
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT) {
                        System.out.print(delta.text());
                    }
                }

                // Told after everything the turn said up to its stop; the answers set it going again.
                @Override
                public void waiting(Turn turn) {
                    List<InterruptionAnswer> answers = new ArrayList<>();
                    for (Interruption waiting : turn.interruptions()) {
                        System.out.println("Allow " + waiting.call().toolName() + " " + waiting.runsWith() + "? [y/n]");
                        answers.add("y".equals(console.nextLine())
                                ? InterruptionAnswer.approve(waiting.id())
                                : InterruptionAnswer.reject(waiting.id(), "the user said no"));
                    }
                    runtime.turnService().submitResume(turn.id(), answers);
                }

                @Override
                public void ended(Turn turn) {
                    over.complete(turn);
                }
            });
            System.out.printf("%n[%s]%n", over.join().status());
        }
    }

    private static void print(TurnEvent event) {
        switch (event.event()) {
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  " + result.toolName() + " -> " + result.result().strip());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            default -> { }
        }
    }
}
