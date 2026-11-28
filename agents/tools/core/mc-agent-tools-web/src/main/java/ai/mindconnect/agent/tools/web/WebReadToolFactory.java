package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import okhttp3.OkHttpClient;

import java.util.Optional;
import java.util.ServiceLoader;

public final class WebReadToolFactory implements ToolFactory {

    /**
     * Module-owned client with bounded timeouts (see
     * {@link WebToolsHttpClient}). We deliberately do NOT take an
     * {@link OkHttpClient} from the {@link ToolEnvironment}: the host's
     * primary client is tuned for SSE streams (read-timeout=0) and would
     * let a hanging fetch stall the whole agent.
     */
    private final OkHttpClient httpClient = WebToolsHttpClient.get();

    @Override public String name() { return "web_read"; }

    @Override public String group() { return "web"; }

    /** Reads what is neither HTML nor text; empty where no module that reads documents is installed. */
    private Optional<DocumentTextReader> documents = Optional.empty();

    /** The host's document reader, else the one registered on the classpath (with mc-agent-tools-document). */
    @Override public void bind(ToolEnvironment env) {
        documents = env.get(DocumentTextReader.class)
                .or(() -> ServiceLoader.load(DocumentTextReader.class).findFirst());
    }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new WebReadTool(httpClient, documents);
    }
}
