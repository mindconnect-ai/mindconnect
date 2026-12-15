package ai.mindconnect.agent.plugin.toolregistry;

import java.util.List;

import ai.mindconnect.agent.tool.port.out.ToolFactory;

/**
 * Tools of the program that are made only when the tool registry is first asked for, not while the plugins
 * install: the beans of an application, say, which may themselves need the runtime. Contributed; asked once,
 * after the {@link ToolFactory} contributions, which come first.
 */
@FunctionalInterface
public interface ToolFactorySource {

    List<ToolFactory> factories();
}
