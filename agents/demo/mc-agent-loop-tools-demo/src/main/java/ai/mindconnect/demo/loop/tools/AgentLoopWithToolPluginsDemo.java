package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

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

        try (LlmRuntime llm = openAi();
             AgentLoopPluginToolResolver tools = AgentLoopPluginToolResolver.load(workspace,
                     Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                     List.of("file_list", "file_read", "file_write", "bash", "web_search", "web_read")::contains)) {

            LlmChatProvider model = new LlmChatProvider(llm.chat(), "openai-mini",
                    "You are a helpful assistant working in a directory of your own. Use the tools.", tools);
            AgentLoop loop = DefaultAgentLoop.of(model, tools);

            TurnOutcome outcome = loop.start(
                    TurnContext.of(new InMemoryTurnJournal(), Console::print),
                    TurnMessage.user(args.length > 0 ? String.join(" ", args) : DEFAULT_TASK));

            System.out.println("\n[" + outcome + "]");
        }
    }

    /** The LLM gateway with our providers and one OpenAI model, which it closes when it is closed. */
    private static LlmRuntime openAi() {
        return LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(
                    InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", McEnv.get("OPENAI_API_KEY", ""))
                    )
                )
                .build();
    }
}
