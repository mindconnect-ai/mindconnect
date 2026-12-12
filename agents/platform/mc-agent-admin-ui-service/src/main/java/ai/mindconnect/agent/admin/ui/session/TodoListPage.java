package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.admin.ui.route.SessionRoutes;
import ai.mindconnect.agent.tools.todo.TodoItem;
import ai.mindconnect.agent.tools.todo.TodoList;
import ai.mindconnect.agent.tools.todo.TodoStatus;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Todo-list inspector of a session: the agent's checklist, the items the LLM
 * sees as {@code {{ todo_list_md }}}, with a summary and a Clear action.
 */
final class TodoListPage {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final SessionId session;
    private final String agentName;
    private final TodoList list;

    /** @param agentName the agent the session runs as, for the heading */
    public TodoListPage(SessionId session, String agentName, TodoList list) {
        this.session = session;
        this.agentName = agentName;
        this.list = list;
    }

    public UiPage render() {
        String sessionId = session.value();
        UiList items = items();
        if (!list.isEmpty()) {
            items.action(UiAction.danger("clear", "Clear list").icon("delete")
                    .confirm("Clear the entire todo list? The model will start fresh on its next turn.")
                    .onClick(SessionRoutes.clearTodos(sessionId)));
        }
        long open = list.items().stream().filter(i -> i.status() != TodoStatus.COMPLETED).count();
        var section = UiSection.of("todos-session-" + sessionId, "Todos — " + agentName + summary(open))
                .section("todos", "Todos", items);
        return UiPage.of("/admin/sessions/" + sessionId + "/todos", section);
    }

    private UiList items() {
        String header = list.isEmpty()
                ? "No todos yet"
                : list.items().size() + " items · updated " + DT_FMT.format(list.updatedAt());
        var ui = UiList.of("todo-list-" + session.value(), header);
        if (list.isEmpty()) {
            return ui.item(UiList.Item.of("empty", "(no todos)")
                    .description("The agent has not published a plan for this session yet. "
                            + "Ask it to do something non-trivial and the `todo_write` tool "
                            + "should appear in the next turn."));
        }
        for (TodoItem item : list.items()) {
            String glyph = switch (item.status()) {
                case PENDING -> "☐";
                case IN_PROGRESS -> "▶";
                case COMPLETED -> "✓";
            };
            String desc = switch (item.status()) {
                case PENDING -> "pending";
                case IN_PROGRESS -> "in progress";
                case COMPLETED -> "completed";
            };
            ui.item(UiList.Item.of("todo-" + item.id(), glyph + "  " + item.displayText()).description(desc));
        }
        return ui;
    }

    private String summary(long open) {
        if (list.isEmpty()) return "  —  empty";
        int total = list.items().size();
        long done = list.countByStatus(TodoStatus.COMPLETED);
        return String.format("  —  %d / %d done, %d open", done, total, open);
    }
}
