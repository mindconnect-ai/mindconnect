package ai.mindconnect.agent.tools.browser;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;

public final class WebReadBrowserToolFactory implements ToolFactory {

    @Override public String name() { return WebReadBrowserTool.NAME; }

    @Override public String group() { return "web"; }

    @Override
    public void bind(ToolEnvironment env) {
        // Nothing to wire: the Playwright singleton starts on first use.
    }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new WebReadBrowserTool();
    }
}
