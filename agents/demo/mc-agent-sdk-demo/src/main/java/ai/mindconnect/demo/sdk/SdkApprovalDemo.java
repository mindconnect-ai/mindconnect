package ai.mindconnect.demo.sdk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.runtime.api.domain.Turn;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * The approval demo through the SDK: the agent may write files freely, but every
 * bash command waits until someone at the console allows it — once ({@code y}),
 * for the rest of the session ({@code a}), or not at all (anything else, sent to
 * the model as the reason). The SDK installs the permission capability; one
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

        try (LlmRuntime llm = LlmRuntime.builder()
                     .gatewayProvider(LlmStandardProviders.create())
                     .configRepository(InMemoryLlmConfigRepository.of(
                             LlmConfig.openAi("openai-mini", "gpt-5.4-mini", McEnv.get("OPENAI_API_KEY", ""))))
                     .build();
             AgentRuntime runtime = AgentRuntime.builder()
                     .model(llm.chat())
                     .agent(assistant)
                     .toolResolver(AgentLoopPluginToolResolver.load(workspace, Map.of(),
                             List.of("file_write", "bash")::contains))
                     .permissionRule(PermissionRule.ask("bash"))
                     .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            String task = args.length > 0 ? String.join(" ", args) : DEFAULT_TASK;
            System.out.println("> " + task);
            Turn turn = runtime.start(session, task, Console::print);
            while (turn.waitsForAnswer()) {
                turn = runtime.resume(turn, Console::print,
                        turn.interruption().stream().map(waiting -> answerAt(console, waiting)).toList());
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
