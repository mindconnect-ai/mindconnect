package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Setting;
import okhttp3.OkHttpClient;

import java.util.Optional;

public final class WebSearchToolFactory implements ToolFactory {

    /**
     * The Tavily API key {@code web_search} searches with; without one the tool is not offered.
     * On a server it is {@code mindconnect.tools.tavily-api-key}.
     */
    public static final Setting<String> API_KEY = Setting.text("tools.tavily-api-key",
            "the Tavily API key web_search searches with").defaultsTo("").asSecret();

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
        this.apiKey = env.setting(API_KEY);
        this.json = env.require(JsonMapperFactory.class);
    }

    /** Without a key there is nothing to search with; said only where an agent names the tool. */
    @Override public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override public String unavailableBecause() {
        return API_KEY.key() + " is not set (WebSearchToolFactory.API_KEY; on a server: mindconnect."
                + API_KEY.key() + ")";
    }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new WebSearchTool(apiKey, httpClient, json);
    }
}
