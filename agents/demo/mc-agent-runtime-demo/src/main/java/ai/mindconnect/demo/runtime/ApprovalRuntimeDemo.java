package ai.mindconnect.demo.runtime;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.runtime.adapter.tool.AgentRuntimePluginToolResolver;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.InterruptionAnswer;
import ai.mindconnect.agent.runtime.api.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.agent.runtime.capabilities.permission.InMemoryApprovalMemory;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionEffect;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * Tools that wait for a person: the agent may write files freely, but every bash
 * command waits until someone at the console allows it — once ({@code y}), for
 * the rest of the session ({@code a}), or not at all ({@code n}, with the reason
 * sent to the model). The permission capability asks; the turn stops, and
 * {@code TurnService.resume} carries the answers back.
 *
 * <p>Makes paid calls to OpenAI ({@code OPENAI_API_KEY}).
 */
public final class ApprovalRuntimeDemo {

    private static final String DEFAULT_TASK = "Write hello.txt containing 'hello', then use bash to show the "
            + "directory listing and the file's content.";

    private ApprovalRuntimeDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("runtime-approval-demo");
        System.out.println("workspace: " + workspace);
        AgentDefinition assistant = new AgentDefinition("assistant", "Works in a directory of its own.",
                "You are a helpful assistant working in a directory of your own. Use the tools.",
                ModelSettings.ofModel(OpenAi.CONFIG),
                List.of(ToolBinding.of("file_write"),
                        new ToolBinding("bash", false, Map.of(PermissionPlugin.NEEDS_APPROVAL, true))),
                10, Map.of());
        PermissionPlugin permissions = new PermissionPlugin(PermissionEffect.ALLOW,
                new InMemoryApprovalMemory(ScopeSupplier.fixed(new Namespace("demo"))));
        BufferedReader console = new BufferedReader(new InputStreamReader(System.in));

        try (LlmRuntime llm = OpenAi.llmRuntime();
             AgentRuntimePluginToolResolver tools = AgentRuntimePluginToolResolver.load(workspace, Map.of(),
                     List.of("file_write", "bash")::contains);
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chat(), tools, List.of(), List.of(permissions))) {

            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            TurnConsole.ask(runtime, session, args.length > 0 ? String.join(" ", args) : DEFAULT_TASK,
                    request -> askAtConsole(console, request));
        }
    }

    /** y: this once, a: for the rest of the session, anything else: no, with the line as the reason. */
    private static InterruptionAnswer askAtConsole(BufferedReader console, TurnInterruptionEvent.ApprovalRequested request) {
        System.out.print("  allow " + request.toolName() + " " + request.arguments() + "? [y/a/n] ");
        String line = readLine(console);
        System.out.println(line == null ? "(no input: y)" : "");
        String answer = line == null ? "y" : line.strip();
        return switch (answer) {
            case "y" -> InterruptionAnswer.approve(request.requestId());
            case "a" -> InterruptionAnswer.approveAlways(request.requestId());
            default -> InterruptionAnswer.reject(request.requestId(), answer.isEmpty() ? "no" : answer);
        };
    }

    private static String readLine(BufferedReader console) {
        try {
            return console.readLine();
        } catch (IOException e) {
            return null;
        }
    }
}
