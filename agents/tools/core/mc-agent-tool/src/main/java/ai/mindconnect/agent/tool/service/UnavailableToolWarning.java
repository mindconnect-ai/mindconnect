package ai.mindconnect.agent.tool.service;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Says once per runtime that a tool an agent names is unavailable, and why. One runtime may hold
 * two {@link SpiToolRegistry} over the same class path — the builder's built-in tools beside its
 * tool registry — and both would say it: the runtime gives both one of these through their
 * {@code ToolEnvironment}. A registry whose environment has none says it once itself.
 */
public final class UnavailableToolWarning {

    private static final Logger log = LoggerFactory.getLogger(SpiToolRegistry.class);

    /** Tool name and reason of each warning said. */
    private final Set<String> told = ConcurrentHashMap.newKeySet();

    /** Warns that {@code toolName} is unavailable because of {@code lacking}, unless said already. */
    public void warnOnce(String toolName, String lacking) {
        if (told.add(toolName + ": " + lacking)) {
            log.warn("Tool '{}' is named by an agent but unavailable: {} — agents run without it",
                    toolName, lacking);
        }
    }
}
