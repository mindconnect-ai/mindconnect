package ai.mindconnect.demo.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.runtime.adapter.tool.AgentRuntimePluginToolResolver;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * An agent with our real tools on the runtime: it searches the web, writes what
 * it found to a file and shows the file with bash. Its {@link ToolBinding}s name
 * the tools; {@link AgentRuntimePluginToolResolver} brings them from the plugins on the classpath.
 * Files and bash work in a fresh temporary directory, which stays for a look.
 *
 * <p>Makes paid calls to OpenAI and Tavily ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY}).
 */
public final class ToolPluginsRuntimeDemo {

    private static final String DEFAULT_TASK = "Search the web for the current Java LTS release and its release "
            + "date. Write a short note with what you found and the source URL to notes.md, then show the file "
            + "and its line count with bash.";

    private ToolPluginsRuntimeDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("runtime-tools-demo");
        System.out.println("workspace: " + workspace);
        AgentDefinition assistant = new AgentDefinition("assistant", "Works in a directory of its own.",
                "You are a helpful assistant working in a directory of your own. Use the tools.",
                ModelSettings.ofModel(OpenAi.CONFIG),
                ToolBinding.allOf("file_list", "file_read", "file_write", "bash", "web_search", "web_read"),
                15, Map.of());

        try (LlmRuntime llm = OpenAi.llmRuntime();
             AgentRuntimePluginToolResolver tools = AgentRuntimePluginToolResolver.load(workspace,
                     Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                     List.of("file_list", "file_read", "file_write", "bash", "web_search", "web_read")::contains);
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chat(), tools, List.of(), List.of())) {

            Session session = runtime.sessionService().open(new SessionSpec(UserId.of("demo"), null, assistant, Map.of()));
            TurnConsole.ask(runtime, session, args.length > 0 ? String.join(" ", args) : DEFAULT_TASK);
        }
    }
}
