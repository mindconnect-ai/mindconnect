package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiPath;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.service.CallerSessionAccess;
import ai.mindconnect.agent.admin.ui.page.MemoryPage;
import ai.mindconnect.agent.admin.ui.page.TodoListPage;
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
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A session's working memory and todos, each as a page or as a dialog over the chat; the traces are
 * {@link SessionTraceUiService}'s. Only for the session's owner and an admin of its namespace: any other session is
 * not found. Where the memory cannot be had, the refusal's code is {@value #UNAVAILABLE} (503); a compression that
 * fails, {@value #FAILED} (500).
 */
@UiEndpoint(name = "Session", value = "/admin/api/sessions/{sessionId}", routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionUiService {

    /** The code of a refusal for what this runtime cannot show now; its message is the answer's text. */
    public static final String UNAVAILABLE = "UNAVAILABLE";
    /** The code of a refusal for an action that failed; its message is the answer's text. */
    public static final String FAILED = "FAILED";

    private static final Logger log = LoggerFactory.getLogger(SessionUiService.class);

    private final PluginRegistry registry;
    private final SessionManagement sessionManagement;
    private final TodoListService todoListService;
    private final ObjectMapper json;
    /** Whether the caller may look into a session: its owner or an admin of its namespace. */
    private final CallerSessionAccess sessionAccess;

    public SessionUiService(PluginRegistry registry, TodoListService todoListService,
                            CallerSessionAccess sessionAccess) {
        this.registry = registry;
        this.sessionManagement = registry.get(SessionManagement.class);
        this.todoListService = todoListService;
        this.json = registry.get(ObjectMapper.class);
        this.sessionAccess = sessionAccess;
    }

    /**
     * A dialog over whatever is on screen: the chat page underneath is never
     * re-rendered, so scroll position and stream state survive.
     */
    static UiPatch sessionDialog(String title, UiPage inner) {
        var dlg = UiDialog.of(title, null, inner.getNode());
        dlg.setId("session-dialog");
        dlg.withCssClass("sui-dialog--wide");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("session-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dlg));
    }

    /** Without {@code seq} the whole page, or the dialog; with it a patch of only the detail pane. Page or patch. */
    @UiGet("/memory")
    public UiResponse memory(@UiPath("sessionId") String sessionIdValue, @UiQuery Integer seq,
                             @UiQuery boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        ManagedSession session = accessible(sessionId);
        var memory = safeMemorySnapshot(sessionId);
        if (memory == null) {
            throw new DomainException(UNAVAILABLE, "Working memory unavailable for this session");
        }
        var page = new MemoryPage(session.id(), agentNameOf(session), memory, json);
        if (seq != null) return UiResponse.patch(page.selectEntry(seq));
        if (dialog) return UiResponse.patch(sessionDialog("Working Memory", page.render()));
        return UiResponse.page(page.render());
    }

    /** Answers the re-rendered page, so the operator sees the effect at once. */
    @UiPost("/memory/compress")
    public UiPage compressMemory(@UiPath("sessionId") String sessionIdValue) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        ManagedSession session = accessible(sessionId);
        try {
            registry.get(MemoryCompaction.class).compact(sessionId);
        } catch (Exception e) {
            log.warn("Failed to compress memory for session {}: {}", sessionId, e.getMessage());
            throw new DomainException(FAILED, "Compression failed: " + e.getMessage());
        }
        var memory = safeMemorySnapshot(sessionId);
        if (memory == null) {
            throw new DomainException(UNAVAILABLE, "Working memory unavailable after compression");
        }
        return new MemoryPage(sessionId, agentNameOf(session), memory, json).render();
    }

    /** The checklist the LLM is fed via {@code todo_list_md}. Page or patch. */
    @UiGet("/todos")
    public UiResponse todos(String sessionId, @UiQuery boolean dialog) {
        UiPage page = todosPage(SessionId.of(sessionId));
        if (dialog) return UiResponse.patch(sessionDialog("Todos", page));
        return UiResponse.page(page);
    }

    /** Answers the emptied page. */
    @UiDelete("/todos")
    public UiPage clearTodos(String sessionId) {
        SessionId id = SessionId.of(sessionId);
        accessible(id);
        todoListService.clear(id);
        return todosPage(id);
    }

    private UiPage todosPage(SessionId sessionId) {
        ManagedSession session = accessible(sessionId);
        return new TodoListPage(sessionId, agentNameOf(session), todoListService.load(sessionId)).render();
    }

    /** A session the caller may not look into is answered like a missing one. */
    private ManagedSession accessible(SessionId sessionId) {
        return sessionAccess.ownedOrAdministered(sessionId)
                .orElseThrow(() -> DomainException.notFound("Session", sessionId.value()));
    }

    /** A session without an agent is still shown. */
    private String agentNameOf(ManagedSession session) {
        return sessionManagement.findAgent(session.id()).map(AgentDefinition::name).orElse("(no agent)");
    }

    /** What the session's agent would be sent now, or null when that cannot be told. */
    private WorkingMemory safeMemorySnapshot(SessionId sessionId) {
        try {
            return registry.get(MemoryInspection.class).inspect(sessionId);
        } catch (Exception e) {
            log.warn("Failed to load working memory for session {}: {}", sessionId, e.getMessage());
            return null;
        }
    }
}
