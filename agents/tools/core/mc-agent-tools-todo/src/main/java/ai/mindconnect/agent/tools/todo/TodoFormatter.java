package ai.mindconnect.agent.tools.todo;

/**
 * A {@link TodoList} as a Markdown checklist; the non-standard {@code [~]}
 * marks the item in progress so the model spots it at a glance.
 */
public final class TodoFormatter {

    private TodoFormatter() {}

    public static String render(TodoList list) {
        if (list == null || list.isEmpty()) return "(no todos)";
        StringBuilder sb = new StringBuilder();
        for (TodoItem item : list.items()) {
            sb.append(glyph(item.status())).append(' ').append(item.displayText()).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    private static String glyph(TodoStatus status) {
        return switch (status) {
            case PENDING     -> "[ ]";
            case IN_PROGRESS -> "[~]";
            case COMPLETED   -> "[x]";
        };
    }
}
