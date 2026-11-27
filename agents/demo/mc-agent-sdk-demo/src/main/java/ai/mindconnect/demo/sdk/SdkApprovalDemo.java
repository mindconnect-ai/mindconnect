package ai.mindconnect.demo.sdk;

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
import ai.mindconnect.agent.runtime.api.port.out.ToolResolver;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionEffect;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The approval demo through the SDK: the agent may write files freely, but every
 * bash command waits until someone at the console allows it — once ({@code y}),
 * for the rest of the session ({@code a}), or not at all (anything else, sent to
 * the model as the reason). The SDK installs the permission capability; one
 * {@code permission("bash", ASK)} makes bash ask.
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
             AgentRuntimePluginToolResolver tools = AgentRuntimePluginToolResolver.load(workspace, Map.of(),
                     List.of("file_write", "bash")::contains);
             AgentRuntime runtime = AgentRuntime.builder()
                     .model(llm.chat())
                     .agent(assistant)
                     .plugin(toolSource(tools))
                     .permission("bash", PermissionEffect.ASK)
                     .build()) {

            Session session = runtime.sessions().open(SessionSpec.of(UserId.of("demo"), assistant));
            SdkTurnConsole.ask(runtime, session, args.length > 0 ? String.join(" ", args) : DEFAULT_TASK,
                    request -> answerAt(console, request));
        }
    }

    /** The SDK takes single tools; a resolver of many comes in as a plugin that contributes it. */
    private static Plugin toolSource(ToolResolver tools) {
        return new Plugin() {
            @Override
            public String name() {
                return "plugin-tools";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.contribute(ToolResolver.class, tools);
            }
        };
    }

    /** y: this once, a: for the rest of the session, anything else: no, with the line as the reason. */
    private static InterruptionAnswer answerAt(BufferedReader console, TurnInterruptionEvent.ApprovalRequested request) {
        System.out.print("  allow " + request.toolName() + " " + request.arguments() + "? [y/a/n] ");
        String line;
        try {
            line = console.readLine();
        } catch (IOException e) {
            line = null;
        }
        String answer = line == null ? "y" : line.strip();
        System.out.println(line == null ? "(no input: y)" : "");
        return switch (answer) {
            case "y" -> InterruptionAnswer.approve(request.requestId());
            case "a" -> InterruptionAnswer.approveAlways(request.requestId());
            default -> InterruptionAnswer.reject(request.requestId(), answer.isEmpty() ? "no" : answer);
        };
    }
}
