package ai.mindconnect.agent.tools.browser;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tools.web.WebReadToolFactory;

import java.util.Optional;
import java.util.Set;

public final class WebReadBrowserToolFactory implements ToolProvider {

    private boolean internalAddresses;

    @Override public Set<String> toolNames() { return Set.of(WebReadBrowserTool.NAME); }

    @Override public String group() { return "web"; }

    @Override
    public void bind(ToolEnvironment env) {
        // The Playwright singleton starts on first use; only the setting web_read shares is read here.
        internalAddresses = env.getSetting(WebReadToolFactory.INTERNAL_ADDRESSES);
    }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new WebReadBrowserTool(internalAddresses));
    }
}
