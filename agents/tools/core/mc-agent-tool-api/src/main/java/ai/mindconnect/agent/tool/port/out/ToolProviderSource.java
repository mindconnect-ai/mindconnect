package ai.mindconnect.agent.tool.port.out;

import java.util.List;

/**
 * Tools of the program that are made only when the tool registry is first asked for, not while the plugins
 * install: the beans of an application, say, which may themselves need the runtime. Contributed; asked once,
 * after the {@link ToolProvider} contributions, which come first.
 */
@FunctionalInterface
public interface ToolProviderSource {

    List<ToolProvider> providers();
}
