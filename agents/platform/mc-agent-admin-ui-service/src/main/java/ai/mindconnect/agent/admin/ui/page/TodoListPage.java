package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.TodoListComponent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.tools.todo.TodoList;
import ai.mindconnect.agent.tools.todo.TodoStatus;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;

/**
 * Todo-list inspector of a session, with a summary and a Clear action.
 */
public final class TodoListPage extends AdminPage {

    private final SessionId session;
    private final String agentName;
    private final TodoList list;

    private final TodoListComponent todoList;

    /** @param agentName the agent the session runs as, for the heading */
    public TodoListPage(SessionId session, String agentName, TodoList list) {
        this.session = session;
        this.agentName = agentName;
        this.list = list;
        this.todoList = new TodoListComponent(session, list);
    }

    @Override
    public UiPage render() {
        String sessionId = session.value();

        UiList listUi = todoList.render();

        if (!list.isEmpty()) {
            UiAction clearAction = UiAction.danger("clear", "Clear list").icon("delete")
                    .confirm("Clear the entire todo list? The model will start fresh on its next turn.")
                    .dispatch("DELETE", "/admin/api/sessions/" + sessionId + "/todos");
            listUi.action(clearAction);
        }

        long open = list.items().stream()
                .filter(i -> i.status() != TodoStatus.COMPLETED).count();
        String title = "Todos — " + agentName + summary(open);

        var section = UiSection.of("todos-session-" + sessionId, title)
                .section("todos", "Todos", listUi);

        return UiPage.of("/admin/sessions/" + sessionId + "/todos", section);
    }

    private String summary(long open) {
        if (list.isEmpty()) return "  —  empty";
        int total = list.items().size();
        long done = list.countByStatus(TodoStatus.COMPLETED);
        return String.format("  —  %d / %d done, %d open", done, total, open);
    }
}
