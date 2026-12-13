package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.ui.model.UiList;

/**
 * Shared by the admin screens: a list section that folds away under a "label (count)" heading
 * whose count a patch can update.
 */
public final class CollapsibleGroup {

    private CollapsibleGroup() {
    }

    public static UiList.Item item(String id, String label, int count, UiList content) {
        return UiList.Item.of(id, "")
                .content(content)
                .collapsible(summary(label, count), false, summaryId(id));
    }

    public static String id(String prefix, String key) {
        return prefix + key.toLowerCase().replaceAll("\\W+", "-");
    }

    public static String summaryId(String id) {
        return id + "-sum";
    }

    public static String summary(String label, int count) {
        return label + "  (" + count + ")";
    }

    public static String displayGroup(String group) {
        if (group == null || group.isBlank()) return "General";
        return capitalize(group);
    }

    public static String capitalize(String text) {
        return text == null || text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
