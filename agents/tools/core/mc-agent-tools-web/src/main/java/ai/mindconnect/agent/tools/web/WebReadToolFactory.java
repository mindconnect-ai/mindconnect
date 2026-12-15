package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.plugin.setting.Setting;
import okhttp3.OkHttpClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

public final class WebReadToolFactory implements ToolFactory {

    /**
     * Whether {@code web_read} and {@code web_read_browser} may read loopback, private-network and
     * link-local addresses; off, they read public pages only ({@link WebAddressPolicy}). On a server
     * it is {@code mindconnect.tools.web.internal-addresses}.
     */
    public static final Setting<Boolean> INTERNAL_ADDRESSES = Setting.flag("tools.web.internal-addresses",
            "whether web_read and web_read_browser may read loopback, private-network and link-local addresses")
            .defaultsTo(false);

    private final OkHttpClient httpClient = WebToolsHttpClient.get();
    private boolean internalAddresses;

    /** Turns what a URL answers with into Markdown; HTML and text only until {@link #bind}. */
    private DocumentTextReader reader = new HtmlTextReader();

    @Override public String name() { return WebReadTool.NAME; }

    @Override public String group() { return "web"; }

    /**
     * The chain {@code web_read} reads with: the host's reader, the readers registered on the classpath
     * (with mc-agent-tools-document, Tika's for documents), and jsoup's for HTML and text last.
     */
    @Override public void bind(ToolEnvironment env) {
        internalAddresses = env.getSetting(INTERNAL_ADDRESSES);
        List<DocumentTextReader> chain = new ArrayList<>();
        env.find(DocumentTextReader.class).ifPresent(chain::add);
        ServiceLoader.load(DocumentTextReader.class).forEach(chain::add);
        chain.add(new HtmlTextReader());
        reader = DocumentTextReader.combined(chain);
    }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new WebReadTool(httpClient, reader, internalAddresses);
    }
}
