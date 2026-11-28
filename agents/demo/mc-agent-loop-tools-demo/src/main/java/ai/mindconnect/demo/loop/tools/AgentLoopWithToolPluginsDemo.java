package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * An agent with our real tools: it searches the web, writes what it found to a
 * file and shows the file with bash. Files and bash work in a fresh temporary
 * directory, which stays for a look.
 *
 * <p>Makes paid calls to OpenAI and Tavily; the keys come from the environment
 * or the repository's {@code mc.env} ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY}).
 */
public final class AgentLoopWithToolPluginsDemo {

    private static final String DEFAULT_TASK = "Search the web for the current Java LTS release and its release date. "
            + "Write a short note with what you found and the source URL to notes.md, then show the file "
            + "and its line count with bash.";

    private AgentLoopWithToolPluginsDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("tools-demo");
        System.out.println("workspace: " + workspace);

        try (LlmRuntime llm = OpenAi.llmRuntime();
             AgentLoopPluginToolResolver tools = AgentLoopPluginToolResolver.load(workspace,
                     Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                     List.of("file_list", "file_read", "file_write", "bash", "web_search", "web_read")::contains)) {

            AgentLoop loop = DefaultAgentLoop.of(LlmChatModelGateway.of(llm.chat(), "openai-mini"),
                    "You are a helpful assistant working in a directory of your own. Use the tools.", tools);

            TurnOutcome outcome = loop.start(
                    TurnContext.of(new InMemoryTurnJournal(), Console::print),
                    TurnMessage.user(args.length > 0 ? String.join(" ", args) : DEFAULT_TASK));

            System.out.println("\n[" + outcome + "]");
        }
    }
}
