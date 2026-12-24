package ai.mindconnect.agent.api.service.todo;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tools.todo.TodoListService;

/** The todo list of a session the caller may see: read, and cleared when the agent's plan is no longer wanted. */
public final class SessionTodoApiService {

    private final ManagementRuntime runtime;

    public SessionTodoApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public TodoListView getTodos(SessionId sessionId) {
        return TodoListView.of(todoListService().load(existing(sessionId)));
    }

    /** Only who may write to the session clears its list: the todo service asks nobody who calls. */
    public void clear(SessionId sessionId) {
        runtime.sessionManagement().findSession(sessionId)
                .filter(session -> runtime.accessGuard().allows(runtime.scope().user(), AccessAction.WRITE,
                        AccessResource.Session.of(session.id(), session.userId())))
                .orElseThrow(RequestRefusedException::noSuchSession);
        todoListService().clear(sessionId);
    }

    private SessionId existing(SessionId sessionId) {
        runtime.sessionManagement().findSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
        return sessionId;
    }

    private TodoListService todoListService() {
        return runtime.find(TodoListService.class).orElseThrow(() -> new NotConfiguredException("The todo tools"));
    }
}
