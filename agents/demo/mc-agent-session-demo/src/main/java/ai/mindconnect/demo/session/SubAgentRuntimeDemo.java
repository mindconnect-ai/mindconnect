package ai.mindconnect.demo.session;

import java.io.IOException;
import ai.mindconnect.agent.session.api.domain.AgentMetadata;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.plugin.toolregistry.SessionToolRegistryResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;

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

        AgentDefinition assistant = AgentMetadata.withSubAgents(mainAssistant, List.of("web-researcher"));

        try (LlmGatewayBundle llm = OpenAi.llmGatewayBundle();
             SessionToolRegistryResolver tools = SessionToolRegistryResolver.load(Files.createTempDirectory("runtime-subagent-demo"),
                     Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
                     List.of("web_search", "web_read")::contains);
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chatGateway(), tools, List.of(researcher),
                     List.of(new SubAgentPlugin()))) {

            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            TurnConsole.ask(runtime, session, args.length > 0 ? String.join(" ", args) : DEFAULT_QUESTION);
        }
    }
}
