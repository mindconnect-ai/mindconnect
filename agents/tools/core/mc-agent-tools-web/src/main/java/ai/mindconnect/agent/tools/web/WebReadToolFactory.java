package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ChainedDocumentTextReader;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import okhttp3.OkHttpClient;

import java.util.ArrayList;
import java.util.List;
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

    /** Turns what a URL answers with into Markdown; HTML and text only until {@link #bind}. */
    private DocumentTextReader reader = new HtmlTextReader();

    @Override public String name() { return "web_read"; }

    @Override public String group() { return "web"; }

    /**
     * The chain {@code web_read} reads with: the host's reader, the readers registered on the classpath
     * (with mc-agent-tools-document, Tika's for documents), and jsoup's for HTML and text last.
     */
    @Override public void bind(ToolEnvironment env) {
        List<DocumentTextReader> chain = new ArrayList<>();
        env.get(DocumentTextReader.class).ifPresent(chain::add);
        ServiceLoader.load(DocumentTextReader.class).forEach(chain::add);
        chain.add(new HtmlTextReader());
        reader = new ChainedDocumentTextReader(chain);
    }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        return new WebReadTool(httpClient, reader);
    }
}
