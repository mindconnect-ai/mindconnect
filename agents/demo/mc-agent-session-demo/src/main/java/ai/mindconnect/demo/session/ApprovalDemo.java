package ai.mindconnect.demo.session;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * A tool that waits for a person: the agent writes files freely, but every bash command waits until
 * someone at the console allows it. The turn stops waiting for an answer, the program reads {@code y}
 * or {@code n} per call and resumes the turn with the answers.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls), answering at the prompt:
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ApprovalDemo}
 */
public final class ApprovalDemo {

    private ApprovalDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("approval-demo");
        AgentDefinition assistant = AgentDefinition.of("assistant", "Works in a directory of its own.",
                "You work in a directory of your own. Use the tools, then answer in one sentence.")
                .withTool("file_write", "bash");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .tools(BuiltInTools.in(workspace))
                .permissionRule(PermissionRule.ask("bash"))
                .build()) {

            BufferedReader console = new BufferedReader(new InputStreamReader(System.in));
            Session session = runtime.openSession(assistant);
            String task = "Write hello.txt containing 'hello', then use bash to count the characters in it.";
            System.out.println("> " + task);
            Turn turn = runtime.start(session, task, ApprovalDemo::print);
            while (turn.waitsForAnswer()) {
                List<InterruptionAnswer> answers = new ArrayList<>();
                for (Interruption waiting : turn.interruptions()) {
                    System.out.println("Allow " + waiting.call().toolName() + " " + waiting.call().arguments() + "? [y/n]");
                    answers.add("y".equals(console.readLine())
                            ? InterruptionAnswer.approve(waiting.id())
                            : InterruptionAnswer.reject(waiting.id(), "the user said no"));
                }
                turn = runtime.resume(turn, answers, ApprovalDemo::print);
            }
            System.out.printf("%n[%s]%n", turn.status());
        }
    }

    private static void print(SessionEvent event) {
        switch (event.typed()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  " + result.toolName() + " -> " + result.result().strip());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            default -> { }
        }
    }
}
