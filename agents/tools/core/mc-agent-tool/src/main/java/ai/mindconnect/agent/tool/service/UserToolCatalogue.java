package ai.mindconnect.agent.tool.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.tool.domain.ConnectionSpec;

/**
 * What a user may add to their own tools: the installed tools the {@link UserToolPolicy} allows, never the ones
 * that run other agents, and the sets they come in. Empty without a tool registry.
 */
public interface UserToolCatalogue {

    /** The tools a user may add, by group; a group with none is left out. */
    Map<String, Set<String>> getTools();

    /** The tools and tool sets a user may add, for a picker. */
    ToolBundles getBundles();

    /** Whether {@code toolName} names a tool or a tool set a user may add. */
    boolean contains(String toolName);

    /** The tools {@code toolName} stands for: the members of a set, else the tool itself. */
    List<String> getMembers(String toolName);

    /** What {@code toolName} needs connected; for a set, the one provider all its members share. */
    Optional<ConnectionSpec> findConnectionSpec(String toolName);
}
