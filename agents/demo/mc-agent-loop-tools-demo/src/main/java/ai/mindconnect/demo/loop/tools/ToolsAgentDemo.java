package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.agent.loop.service.SynchronousToolExecutor;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;
import ai.mindconnect.llm.runtime.api.port.in.LlmChat;

/**
 * An agent with our real tools: it searches the web, writes what it found to a
 * file and shows the file with bash. The tools are the plugins on the classpath,
 * found through the tool SPI ({@link ToolPlugins}) and offered to the loop by
 * {@code PluginToolResolver}; {@link SynchronousToolExecutor} runs them.
 * Files and bash work in a fresh temporary directory, which stays for a look.
 *
 * <p>Makes paid calls to OpenAI and Tavily; the keys come from the environment
 * or the repository's {@code mc.env} ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY}).
 */
public final class ToolsAgentDemo {

    /** The tools the model is offered, of all the plugins on the classpath. */
    private static final List<String> OFFERED = List.of(
            "file_list", "file_read", "file_write", "grep", "glob", "bash", "web_search", "web_read");

    private ToolsAgentDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("mc-agent-loop-tools-demo");
        LlmStandardProviders providers = LlmStandardProviders.create();
        try (ToolPlugins plugins = new ToolPlugins(McEnv.get("TAVILY_API_KEY", ""));
             LlmRuntime llm = LlmRuntime.builder()
                     .providers(providers.chat())
                     .owns(providers)
                     .config(LlmConfig.openAi("openai-mini", "gpt-5.4-mini", openAiKey()))
                     .build()) {
            ToolResolver tools = plugins.resolve(OFFERED, workspace);
            System.out.println("workspace: " + workspace);
            System.out.println("tools: " + tools.tools().stream().map(ToolDefinition::name).toList());
            run(llm.chat(), tools, args.length > 0 ? String.join(" ", args)
                    : "Search the web for the current Java LTS release and its release date. Write a short "
                    + "note with what you found and the source URL to notes.md, then show the file and its "
                    + "line count with bash.");
        }
    }

    private static void run(LlmChat chat, ToolResolver tools, String task) {
        AgentLoop loop = new DefaultAgentLoop(new DefaultAgentRound(new LlmChatProvider(chat, "openai-mini",
                "You are a helpful assistant working in a directory of your own. Use the tools.",
                tools), new SynchronousToolExecutor(tools)), 15);

        System.out.println("> " + task);
        TurnContext turn = new TurnContext(UUID.randomUUID().toString(), "demo", new InMemoryTurnJournal(),
                ToolsAgentDemo::print, List::of, List.of());
        TurnOutcome outcome = loop.start(turn, TurnMessage.user(List.of(new ContentPart.Text(task))));
        System.out.printf("%n[%s, %d tokens in, %d out]%n", outcome,
                outcome.usage().inputTokens(), outcome.usage().outputTokens());
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + shortened(result.result()));
            case TurnStreamEvent.ToolCallFailed failed ->
                    System.out.println("  " + failed.toolName() + " failed: " + shortened(failed.error()));
            default -> { }
        }
    }

    private static String shortened(String text) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= 160 ? line : line.substring(0, 160) + " …";
    }

    private static String openAiKey() {
        String key = McEnv.get("OPENAI_API_KEY", "");
        if (key.isBlank()) {
            System.err.println("Put OPENAI_API_KEY into mc.env or the environment to run this demo.");
            System.exit(1);
        }
        return key;
    }
}
