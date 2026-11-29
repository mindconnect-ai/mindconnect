package ai.mindconnect.demo.sdk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/**
 * The approval demo through the session builder: the agent may write files freely, but every
 * bash command waits until someone at the console allows it — once ({@code y}),
 * for the rest of the session ({@code a}), or not at all (anything else, sent to
 * the model as the reason). The builder installs the permission capability; one
 * {@code permissionRule(PermissionRule.ask("bash"))} makes bash ask. Our tool plugins come in through
 * {@code toolResolver(...)}, and the runtime closes them with itself.
 *
 * <p>Makes paid calls to OpenAI ({@code OPENAI_API_KEY}).
 */
public final class SdkApprovalDemo {

    private static final String DEFAULT_TASK = "Write hello.txt containing 'hello', then use bash to show the "
            + "directory listing and the file's content.";

    private SdkApprovalDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("sdk-approval-demo");
        System.out.println("workspace: " + workspace);
        AgentDefinition assistant = new AgentDefinition("assistant", "Works in a directory of its own.",
                "You are a helpful assistant working in a directory of your own. Use the tools.",
                ModelSettings.ofModel("openai-mini"), ToolBinding.allOf("file_write", "bash"), 10, Map.of());
        BufferedReader console = new BufferedReader(new InputStreamReader(System.in));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                     .model(OpenAi.config())
                     .agent(assistant)
                     .toolPlugin(workspace, Map.of(), List.of("file_write", "bash")::contains)
                     .permissionRule(PermissionRule.ask("bash"))
                     .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            String task = args.length > 0 ? String.join(" ", args) : DEFAULT_TASK;
            System.out.println("> " + task);
            Turn turn = runtime.start(session, task, Console::print);
            while (turn.waitsForAnswer()) {
                turn = runtime.resume(turn, Console::print,
                        turn.interruptions().stream().map(waiting -> answerAt(console, waiting)).toList());
            }
            System.out.printf("%n[%s]%n", turn.status());
        }
    }

    /** y: this once, a: for the rest of the session, anything else: no, with the line as the reason. */
    private static InterruptionAnswer answerAt(BufferedReader console, Interruption request) {
        System.out.print("  allow " + request.call().toolName() + " " + request.call().arguments() + "? [y/a/n] ");
        String line;
        try {
            line = console.readLine();
        } catch (IOException e) {
            line = null;
        }
        String answer = line == null ? "y" : line.strip();
        System.out.println(line == null ? "(no input: y)" : "");
        return switch (answer) {
            case "y" -> InterruptionAnswer.approve(request.id());
            case "a" -> InterruptionAnswer.approveAlways(request.id());
            default -> InterruptionAnswer.reject(request.id(), answer.isEmpty() ? "no" : answer);
        };
    }
}
