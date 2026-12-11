package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.starter.namespace.NamespaceToolPaths;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.List;
import java.util.Optional;

/**
 * Refuses a tool whose path overrides point outside the namespace's own directory, before it is
 * saved: the tool would work there, and {@code {"baseDir": "/"}} is the whole host. The runtime
 * leaves such an override out as well; this says so while the form is still open.
 */
final class ToolPathRule {

    /** Empty where the installation does not confine tools (one person on their own machine). */
    private final Optional<ToolPathConfinement> confinement;

    ToolPathRule(PluginRegistry registry) {
        this.confinement = NamespaceToolPaths.confinement(registry);
    }

    /** The toast that refuses {@code tool}; empty when it may be saved. */
    Optional<UiPatch> refusal(ToolBinding tool) {
        if (confinement.isEmpty()) return Optional.empty();
        List<String> outside = confinement.get().outside(tool);
        if (outside.isEmpty()) return Optional.empty();
        return Optional.of(UiPatch.of().toast(UiToast.error("The override " + String.join(", ", outside)
                + " must name a directory inside this namespace's own, " + confinement.get().area() + ".")
                .title("Tool not saved")));
    }
}
