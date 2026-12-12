package ai.mindconnect.agent.admin.ui.tool;

import ai.mindconnect.agent.admin.ui.route.ToolCatalogRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Body of the "Settings" modal for one tool: switch it off, let users add it
 * to their own chats, and say what it and its parameters should tell the model.
 *
 * <p>The source's own text sits beside every field, read-only: that makes
 * replacing safe, since an operator sees what they replace and notices when
 * the source has moved on.
 */
final class ToolSettingsComponent implements UiComponent {

    /** The field that says whether users may add the tool to their own chats. */
    public static final String USERS_MAY_ADD = "usersMayAdd";

    private final String toolName;
    private final ToolSettings settings;
    /** What the tool says about itself, before any override. */
    private final String sourceDescription;
    /** parameter name → the source's description (may be blank). */
    private final Map<String, String> sourceParameters;
    private final String message;

    public ToolSettingsComponent(String toolName, ToolSettings settings,
                                 String sourceDescription, Map<String, String> sourceParameters,
                                 String message) {
        this.toolName = toolName;
        this.settings = settings == null ? ToolSettings.none() : settings;
        this.sourceDescription = sourceDescription;
        this.sourceParameters = sourceParameters == null ? Map.of() : sourceParameters;
        this.message = message;
    }

    @Override
    public String id() {
        return "tool-settings-" + toolName;
    }

    public String title() {
        return "Settings for " + toolName;
    }

    @Override
    public UiNode render() {
        UiForm form = UiForm.of(id(), null);

        form.field(UiField.bool("enabled", "Available to agents", settings.enabledOrDefault())
                .asEditable()
                .hint("Off removes it from this catalog and from every agent that binds it. "
                        + "The agent keeps working, minus this one capability."));
        form.field(UiField.bool(USERS_MAY_ADD, "Users may add it to their own chats", usersMayAdd(toolName, settings))
                .asEditable()
                .hint("On, anybody in this namespace can add the tool to their chats on their profile, "
                        + "whatever the agents list. Off by default for every tool that writes, sends, "
                        + "deletes or runs something."));

        if (sourceDescription != null && !sourceDescription.isBlank()) {
            form.field(UiField.textarea("sourceDescription", "What the tool says about itself",
                            sourceDescription)
                    .hint("Read-only. Copy from here if you want to keep part of it — an override "
                            + "replaces this text entirely."));
        }
        form.field(UiField.textarea("description", "Description for the model",
                        settings.description())
                .asEditable()
                .hint("Empty means: use the text above. This is what the model reads when it "
                        + "decides whether to call the tool."));

        // Source parameters plus stored ones: saving replaces the whole map, so what is not rendered is lost.
        Set<String> parameters = new LinkedHashSet<>(sourceParameters.keySet());
        parameters.addAll(settings.parameterDescriptions().keySet());
        parameters.forEach(parameter -> {
            String current = settings.parameterDescriptions().get(parameter);
            String sourceText = sourceParameters.get(parameter);
            form.field(UiField.textarea(parameterField(parameter),
                            "Parameter \"" + parameter + "\"", current)
                    .asEditable()
                    .hint(hintFor(parameter, sourceText)));
        });

        form.action(UiAction.primary("save", "Save").icon("save")
                        .onClick(ToolCatalogRoutes.saveSettings(id(), toolName)))
                .action(UiAction.danger("reset", "Reset to defaults").icon("refresh")
                        .confirm("Drop all settings for '" + toolName + "'?")
                        .onClick(ToolCatalogRoutes.resetSettings(toolName)))
                .action(UiAction.secondary("close", "Close").icon("close")
                        .onClick(DialogPatch.close("tool-settings-dialog")));

        UiStack stack = UiStack.of(id() + "-stack").child(form);
        if (message != null) {
            stack.child(UiStack.of(id() + "-msg")
                    .<UiStack>withCssClass("llm-test-result llm-test-result--ok")
                    .child(UiText.of(id() + "-msg-text", message).<UiText>withCssClass("llm-test-meta")));
        }
        return stack;
    }

    /**
     * What emptying this field would mean. An override for a parameter the
     * tool no longer has is named, or it would sit in the store forever unexplained.
     */
    private String hintFor(String parameter, String sourceText) {
        if (!sourceParameters.containsKey(parameter)) {
            return "The tool has no such parameter (any more) — this override does nothing. "
                    + "Empty the field to drop it.";
        }
        return sourceText == null || sourceText.isBlank()
                ? "The tool says nothing about this parameter. Empty means it stays that way."
                : "Empty means: \"" + sourceText + "\"";
    }

    /** Whether users may add {@code toolName}: what was stored, else the installation's read-only default. */
    public static boolean usersMayAdd(String toolName, ToolSettings settings) {
        return settings.usersMayAdd() != null ? settings.usersMayAdd() : UserToolPolicy.DEFAULT.contains(toolName);
    }

    /** Parameter fields travel under a prefix so the controller can tell them apart. */
    public static String parameterField(String parameter) {
        return "param." + parameter;
    }

    /** The parameter descriptions out of a submitted form, by parameter name. */
    public static Map<String, String> parametersFrom(Map<String, Object> body) {
        Map<String, String> parameters = new LinkedHashMap<>();
        body.forEach((key, value) -> {
            if (key.startsWith("param.") && value != null && !value.toString().isBlank()) {
                parameters.put(key.substring("param.".length()), value.toString().trim());
            }
        });
        return parameters;
    }
}
