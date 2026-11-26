package ai.mindconnect.demo.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.runtime.adapter.tool.AgentRuntimePluginToolResolver;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.agent.runtime.capabilities.subagent.SubAgentPlugin;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * An agent that hands a task to another: the assistant has no web access of its
 * own and names a researcher as its sub-agent; the sub-agent capability gives it
 * {@code run_agent} for that. The researcher runs in a session of its own, under
 * the assistant's, with the web tools.
 *
 * <p>Makes paid calls to OpenAI and Tavily ({@code OPENAI_API_KEY}, {@code TAVILY_API_KEY}).
 */
public final class SubAgentRuntimeDemo {

    private static final String DEFAULT_QUESTION = "What is the latest stable OpenJDK release and when was it "
            + "published? Search the web for current information.";

    private SubAgentRuntimeDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition researcher = new AgentDefinition("web-researcher", "Reads the web and reports what it says.",
                "You are a web researcher. Use web_search, then web_read on the most promising result. "
                        + "Be brief and cite the URLs you used.",
                ModelSettings.ofModel(OpenAi.CONFIG), ToolBinding.allOf("web_search", "web_read"), 10, Map.of());
        AgentDefinition mainAssistant = new AgentDefinition("assistant",
            "Delegates what it cannot do itself.",
            "You have no web access yourself. For anything on the web, call run_agent with name "
                + "\"web-researcher\" and a precise, self-contained task, then answer from its findings.",
            ModelSettings.ofModel(OpenAi.CONFIG), List.of(), 10, Map.of());

        AgentDefinition assistant = SubAgentPlugin.withSubAgents(mainAssistant, List.of("web-researcher"));

        try (LlmRuntime llm = OpenAi.llmRuntime();
             AgentRuntimePluginToolResolver tools = AgentRuntimePluginToolResolver.load(Files.createTempDirectory("runtime-subagent-demo"),
                     Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                     List.of("web_search", "web_read")::contains);
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chat(), tools, List.of(researcher),
                     List.of(new SubAgentPlugin(key -> true, SubAgentPlugin.DEFAULT_MAX_DEPTH)))) {

            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            TurnConsole.ask(runtime, session, args.length > 0 ? String.join(" ", args) : DEFAULT_QUESTION);
        }
    }
}
