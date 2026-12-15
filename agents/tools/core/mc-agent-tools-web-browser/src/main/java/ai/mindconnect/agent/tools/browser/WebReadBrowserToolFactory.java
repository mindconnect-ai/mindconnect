package ai.mindconnect.agent.tools.browser;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tools.web.WebReadToolFactory;

import java.util.Optional;

public final class WebReadBrowserToolFactory implements ToolFactory {

    private boolean internalAddresses;

    @Override public String name() { return WebReadBrowserTool.NAME; }

    @Override public String group() { return "web"; }

    @Override
    public void bind(ToolEnvironment env) {
        // The Playwright singleton starts on first use; only the setting web_read shares is read here.
        internalAddresses = env.getSetting(WebReadToolFactory.INTERNAL_ADDRESSES);
    }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new WebReadBrowserTool(internalAddresses);
    }
}
