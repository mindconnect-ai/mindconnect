package ai.mindconnect.agent.session.domain;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * What a hook at {@link SessionHook#TOOL_OFFER} offers when it adds tools of its own: the tools
 * offered so far, and after them each added one whose name is not offered yet — a tool the agent
 * or another plugin already offers under that name stays as it is.
 */
public final class ToolOffer {

    private ToolOffer() {
    }

    /** {@code offered} with {@code added} after it, where no tool of its name is offered yet. */
    public static List<ToolDefinition> adding(List<ToolDefinition> offered, ToolDefinition added) {
        return adding(offered, List.of(added));
    }

    /** {@code offered} with each of {@code added} after it, where no tool of its name is offered yet. */
    public static List<ToolDefinition> adding(List<ToolDefinition> offered, List<ToolDefinition> added) {
        List<ToolDefinition> out = new ArrayList<>(offered);
        for (ToolDefinition tool : added) {
            if (out.stream().noneMatch(present -> present.name().equals(tool.name()))) {
                out.add(tool);
            }
        }
        return out.size() == offered.size() ? offered : out;
    }
}
