package ai.mindconnect.agent.plugin.toolregistry;

import java.util.Optional;

/**
 * What the host offers a tool beside the runtime's own services — the beans of an application, say.
 * Without one, a tool finds only what the runtime provides.
 */
@FunctionalInterface
public interface HostServiceSource {

    /** The host's service of the type; empty for a type it has not. */
    Optional<?> find(Class<?> type);
}
