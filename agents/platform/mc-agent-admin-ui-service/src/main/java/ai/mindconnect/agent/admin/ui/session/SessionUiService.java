package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiPath;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.api.service.auth.CallerSessionAccess;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Session dialogs: a session's working memory and todos, as a page or as a dialog over the chat. */
@UiEndpoint(name = "Session", value = "/admin/sessions/{sessionId}", routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionUiService {

    public static final String UNAVAILABLE = "UNAVAILABLE";
    public static final String FAILED = "FAILED";

    private static final Logger log = LoggerFactory.getLogger(SessionUiService.class);

    private final PluginRegistry registry;
    private final SessionManagement sessionManagement;
    private final TodoListService todoListService;
    private final ObjectMapper json;
    private final CallerSessionAccess sessionAccess;

    public SessionUiService(PluginRegistry registry, TodoListService todoListService,
                            CallerSessionAccess sessionAccess) {
        this.registry = registry;
        this.sessionManagement = registry.get(SessionManagement.class);
        this.todoListService = todoListService;
        this.json = registry.get(ObjectMapper.class);
        this.sessionAccess = sessionAccess;
    }

    static UiPatch sessionDialog(String title, UiPage inner) {
        return DialogPatch.openWide("session-dialog", title, inner.getNode());
    }

    @UiGet("/memory")
    public UiResponse workingMemory(@UiPath("sessionId") String sessionIdValue, @UiQuery Integer seq,
                             @UiQuery boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        ManagedSession session = ownedOrAdministeredElseNotFound(sessionId);
        var memory = memorySnapshotOrNull(sessionId);
        if (memory == null) {
            throw new DomainException(UNAVAILABLE, "Working memory unavailable for this session");
        }
        var page = new WorkingMemoryPage(session.id(), agentNameOf(session), memory, json);
        if (seq != null) return UiResponse.patch(page.selectEntry(seq));
        if (dialog) return UiResponse.patch(sessionDialog("Working Memory", page.render()));
        return UiResponse.page(page.render());
    }

    @UiPost("/memory/compress")
    public UiPage compressMemory(@UiPath("sessionId") String sessionIdValue) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        ManagedSession session = ownedOrAdministeredElseNotFound(sessionId);
        try {
            registry.get(MemoryCompaction.class).compact(sessionId);
        } catch (Exception e) {
            log.warn("Failed to compress memory for session {}: {}", sessionId, e.getMessage());
            throw new DomainException(FAILED, "Compression failed: " + e.getMessage());
        }
        var memory = memorySnapshotOrNull(sessionId);
        if (memory == null) {
            throw new DomainException(UNAVAILABLE, "Working memory unavailable after compression");
        }
        return new WorkingMemoryPage(sessionId, agentNameOf(session), memory, json).render();
    }

    @UiGet("/todos")
    public UiResponse todos(String sessionId, @UiQuery boolean dialog) {
        UiPage page = todosPage(SessionId.of(sessionId));
        if (dialog) return UiResponse.patch(sessionDialog("Todos", page));
        return UiResponse.page(page);
    }

    @UiDelete("/todos")
    public UiPage clearTodos(String sessionId) {
        SessionId id = SessionId.of(sessionId);
        ownedOrAdministeredElseNotFound(id);
        todoListService.clear(id);
        return todosPage(id);
    }

    private UiPage todosPage(SessionId sessionId) {
        ManagedSession session = ownedOrAdministeredElseNotFound(sessionId);
        return new TodoListPage(sessionId, agentNameOf(session), todoListService.load(sessionId)).render();
    }

    private ManagedSession ownedOrAdministeredElseNotFound(SessionId sessionId) {
        return sessionAccess.ownedOrAdministered(sessionId)
                .orElseThrow(() -> DomainException.notFound("Session", sessionId.value()));
    }

    private String agentNameOf(ManagedSession session) {
        return sessionManagement.findAgent(session.id()).map(AgentDefinition::name).orElse("(no agent)");
    }

    private WorkingMemory memorySnapshotOrNull(SessionId sessionId) {
        try {
            return registry.get(MemoryInspection.class).inspect(sessionId);
        } catch (Exception e) {
            log.warn("Failed to load working memory for session {}: {}", sessionId, e.getMessage());
            return null;
        }
    }
}
