package ai.mindconnect.agent.api.rest.todo;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.todo.SessionTodoApiService;
import ai.mindconnect.agent.api.service.todo.TodoListView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the todo list of a session: what {@link SessionTodoApiService} does, as JSON. */
@Tag(name = "Todos", description = "The todo list an agent keeps for a session.")
@RestController
@RequestMapping("/api/sessions/{sessionId}/todos")
public class SessionTodoApiController {

    private final SessionTodoApiService sessionTodoApiService;

    public SessionTodoApiController(ManagementRuntime runtime) {
        this.sessionTodoApiService = new SessionTodoApiService(runtime);
    }

    @Operation(summary = "Get the todo list of a session",
            description = "Answers {items, updatedAt}, each item {id, content, activeForm, status, order}; no "
                    + "items when the agent keeps no list. 503 (not_configured) without the todo tools.")
    @GetMapping
    public TodoListView getTodos(@PathVariable String sessionId) {
        return sessionTodoApiService.getTodos(SessionId.of(sessionId));
    }

    @Operation(summary = "Clear the todo list of a session")
    @DeleteMapping
    public ResponseEntity<Void> clear(@PathVariable String sessionId) {
        sessionTodoApiService.clear(SessionId.of(sessionId));
        return ResponseEntity.noContent().build();
    }
}
