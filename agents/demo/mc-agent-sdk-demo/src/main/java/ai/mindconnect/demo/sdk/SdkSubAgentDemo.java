package ai.mindconnect.demo.sdk;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.runtime.api.domain.Turn;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.capabilities.subagent.SubAgentPlugin;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * The sub-agent demo through the SDK: the assistant has no web access of its own
 * and names a researcher as its sub-agent. The SDK installs the sub-agent
 * capability; {@code agent(...)} makes the researcher known by name, and the
 * researcher's web tools come from our plugins through {@code toolResolver(...)}.
 *
 * <p>Makes paid calls to OpenAI and Tavily ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY}).
 */
public final class SdkSubAgentDemo {

    private static final String DEFAULT_QUESTION = "What is the latest stable OpenJDK release and when was it "
            + "published? Search the web for current information.";

    private SdkSubAgentDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition researcher = new AgentDefinition("web-researcher", "Reads the web and reports what it says.",
                "You are a web researcher. Use web_search, then web_read on the most promising result. "
                        + "Be brief and cite the URLs you used.",
                ModelSettings.ofModel("openai-mini"), ToolBinding.allOf("web_search", "web_read"), 10, Map.of());
        AgentDefinition assistant = SubAgentPlugin.withSubAgents(new AgentDefinition("assistant",
                "Delegates what it cannot do itself.",
                "You have no web access yourself. For anything on the web, call run_agent with name "
                        + "\"web-researcher\" and a precise, self-contained task, then answer from its findings.",
                ModelSettings.ofModel("openai-mini"), List.of(), 10, Map.of()), List.of("web-researcher"));

        try (LlmRuntime llm = LlmRuntime.builder()
                     .gatewayProvider(LlmStandardProviders.create())
                     .configRepository(InMemoryLlmConfigRepository.of(
                             LlmConfig.openAi("openai-mini", "gpt-5.4-mini", McEnv.get("OPENAI_API_KEY", ""))))
                     .build();
             AgentRuntime runtime = AgentRuntime.builder()
                     .model(llm.chat())
                     .agent(assistant)
                     .agent(researcher)
                     .toolResolver(AgentLoopPluginToolResolver.load(Files.createTempDirectory("sdk-subagent-demo"),
                             Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                             List.of("web_search", "web_read")::contains))
                     .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            String question = args.length > 0 ? String.join(" ", args) : DEFAULT_QUESTION;
            System.out.println("> " + question);
            Turn turn = runtime.start(session, question, Console::print);
            System.out.printf("%n[%s]%n", turn.status());
        }
    }
}
