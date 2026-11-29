package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.jackson.JsonMapperFactory;
import okhttp3.OkHttpClient;

import java.util.Optional;

public final class WebSearchToolFactory implements ToolFactory {

    /** Environment key for the Tavily API key. */
    public static final String TAVILY_API_KEY = "tavilyApiKey";

    /**
     * Module-owned client with bounded timeouts (see
     * {@link WebToolsHttpClient}) — same reasoning as in
     * {@link WebReadToolFactory}.
     */
    private final OkHttpClient httpClient = WebToolsHttpClient.get();
    private String apiKey;
    private JsonMapperFactory json;

    @Override public String name() { return "web_search"; }

    @Override public String group() { return "web"; }

    @Override public void bind(ToolEnvironment env) {
        this.apiKey = env.getString(TAVILY_API_KEY).orElse(null);
        this.json = env.require(JsonMapperFactory.class);
    }

    /** Without a key there is nothing to search with; said only where an agent names the tool. */
    @Override public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override public String unavailableBecause() {
        return "'" + TAVILY_API_KEY + "' is not set (on a server: mindconnect.tools.tavily-api-key)";
    }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new WebSearchTool(apiKey, httpClient, json);
    }
}
