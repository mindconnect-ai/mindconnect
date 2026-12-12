package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.ui.model.UiList;

/**
 * A list section that folds away: an item whose collapse summary, "label  (count)", is its heading.
 * The summary has an id of its own, so a patch can update the count without re-rendering the section.
 */
public final class CollapsibleGroup {

    private CollapsibleGroup() {
    }

    /**
     * The section, closed: a page that opens as a few headings reads at a glance.
     *
     * @param count how many entries the section holds, those in nested sections included
     */
    public static UiList.Item item(String id, String label, int count, UiList content) {
        return UiList.Item.of(id, "")
                .content(content)
                .collapsible(summary(label, count), false, summaryId(id));
    }

    /** The section's id: the prefix and the key, lowercased and with every run of non-word characters a dash. */
    public static String id(String prefix, String key) {
        return prefix + key.toLowerCase().replaceAll("\\W+", "-");
    }

    /** The id of a section's summary, for a patch that changes its count. */
    public static String summaryId(String id) {
        return id + "-sum";
    }

    public static String summary(String label, int count) {
        return label + "  (" + count + ")";
    }

    /** Groups are lowercase machine namespaces ({@code workflow}, {@code gmail}); capitalize for display. */
    public static String displayGroup(String group) {
        if (group == null || group.isBlank()) return "General";
        return capitalize(group);
    }

    /** The first letter upper case: machine names such as {@code workflow} or {@code score} for display. */
    public static String capitalize(String text) {
        return text == null || text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
