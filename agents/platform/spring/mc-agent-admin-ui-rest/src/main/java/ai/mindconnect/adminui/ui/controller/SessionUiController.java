package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.adminui.service.SessionCostService;
import ai.mindconnect.adminui.ui.page.MemoryPage;
import ai.mindconnect.adminui.ui.page.TodosPage;
import ai.mindconnect.adminui.ui.page.TracesPage;
import ai.mindconnect.adminui.ui.component.RoundtripCardComponent;
import ai.mindconnect.adminui.ui.component.TraceTableComponent;
import ai.mindconnect.agent.trace.domain.TraceId;
import ai.mindconnect.agent.trace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.adminui.service.CallerSessionAccess;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.plugin.PluginRegistry;

@RestController
@RequestMapping("/admin/api")
public class SessionUiController {

    /** DOM id of the per-call dialog; one open at a time, re-opening replaces it. */
    static final String TRACE_DIALOG_ID = "trace-dialog";

    private static final Logger log = LoggerFactory.getLogger(SessionUiController.class);

    private final PluginRegistry registry;
    private final SessionManagement sessionManagement;
    private final TodoListService todoListService;
    /** Optional — null in setups where trace persistence is disabled. */
    private final LlmCallTraceRepository traceRepository;
    private final ObjectMapper json;
    private final SessionCostService sessionCostService;
    /** Whether the caller may look into a session: its owner or an admin of its namespace. */
    private final CallerSessionAccess sessionAccess;

    public SessionUiController(PluginRegistry registry,
                             TodoListService todoListService,
                             LlmCallTraceRepository traceRepository,
                             SessionCostService sessionCostService,
                             CallerSessionAccess sessionAccess) {
        this.registry = registry;
        this.sessionCostService = sessionCostService;
        this.sessionAccess = sessionAccess;
        this.sessionManagement = registry.get(SessionManagement.class);
        this.todoListService = todoListService;
        this.traceRepository = traceRepository;
        this.json = registry.get(ObjectMapper.class);
    }

    /** A session the caller may not look into is answered like a missing one. */
    private Optional<ManagedSession> accessible(SessionId sessionId) {
        return sessionAccess.ownedOrAdministered(sessionId);
    }

    /** A session without an agent is still shown. */
    private String agentNameOf(ManagedSession session) {
        return sessionManagement.agentOf(session.id()).map(AgentDefinition::name).orElse("(no agent)");
    }

    /**
     * A dialog over whatever is on screen: the chat page underneath is never
     * re-rendered, so scroll position and stream state survive.
     */
    static ResponseEntity<UiPatch> sessionDialog(SessionId sessionId, String title, UiPage inner) {
        var dlg = ai.mindconnect.ui.model.UiDialog.of(title, null, inner.getNode());
        dlg.setId("session-dialog");
        dlg.withCssClass("sui-dialog--wide");
        return ResponseEntity.ok(UiPatch.of()
                .patch(UiPatch.Operation.remove("session-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dlg)));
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

    /** Without {@code seq} the whole page; with it a patch of only the detail pane. */
    @GetMapping("/sessions/{sessionId}/memory")
    public ResponseEntity<?> getMemory(@PathVariable("sessionId") String sessionIdValue,
                                        @RequestParam(value = "seq", required = false) Integer seq,
                                        @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        return accessible(sessionId).<ResponseEntity<?>>map(session -> {
            var memory = safeMemorySnapshot(sessionId);
            if (memory == null) {
                return ResponseEntity.status(503).body("Working memory unavailable for this session");
            }
            var page = new MemoryPage(session.id(), agentNameOf(session), memory, json);
            if (seq != null) return ResponseEntity.ok(page.selectEntry(seq));
            if (dialog) return sessionDialog(sessionId, "Working Memory", page.render());
            return ResponseEntity.ok(page.render());
        }).orElse(ResponseEntity.notFound().build());
    }

    /** Answers the re-rendered page, so the operator sees the effect at once. */
    @PostMapping("/sessions/{sessionId}/memory/compress")
    public ResponseEntity<?> compressMemory(@PathVariable("sessionId") String sessionIdValue) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        Optional<ManagedSession> session = accessible(sessionId);
        if (session.isEmpty()) return ResponseEntity.notFound().build();
        try {
            registry.get(MemoryCompaction.class).compact(sessionId);
        } catch (Exception e) {
            log.warn("Failed to compress memory for session {}: {}", sessionId, e.getMessage());
            return ResponseEntity.status(500).body("Compression failed: " + e.getMessage());
        }
        var memory = safeMemorySnapshot(sessionId);
        if (memory == null) {
            return ResponseEntity.status(503).body("Working memory unavailable after compression");
        }
        return ResponseEntity.ok(new MemoryPage(sessionId, agentNameOf(session.get()), memory, json).render());
    }

    /** Headers only: the payloads are loaded per row by {@link #getTrace}. */
    @GetMapping("/sessions/{sessionId}/traces")
    public ResponseEntity<?> getTraces(@PathVariable("sessionId") String sessionIdValue,
                                        @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (traceRepository == null) {
            return ResponseEntity.status(503).body("LLM call trace persistence is not enabled");
        }
        return accessible(sessionId)
                .<ResponseEntity<?>>map(session -> {
                    List<LlmCallTraceHeader> traces = loadTraceHeaders(sessionId);
                    var page = new TracesPage(sessionId, agentNameOf(session), traces, sessionCostService.costOfCalls(traces));
                    if (dialog) return sessionDialog(sessionId, "Traces", page.render());
                    return ResponseEntity.ok(page.render());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** A patch of the table alone, so the dialog it sits in stays open. */
    @GetMapping("/sessions/{sessionId}/traces/table")
    public ResponseEntity<?> tracesTable(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestParam(value = "q", required = false) String q,
                                         @RequestParam(value = "page", required = false) Integer page,
                                         @RequestParam(value = "sort", required = false) String sort,
                                         @RequestParam(value = "dir", required = false) String dir) {
        if (traceRepository == null) {
            return ResponseEntity.status(503).body("LLM call trace persistence is not enabled");
        }
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (accessible(sessionId).isEmpty()) return ResponseEntity.notFound().build();
        var query = TraceTableComponent.Query.of(q, page, sort, dir);
        List<LlmCallTraceHeader> traces = loadTraceHeaders(sessionId);
        var table = new TraceTableComponent(sessionId, traces, query).costs(sessionCostService.costOfCalls(traces)).render();
        return ResponseEntity.ok(UiPatch.of()
                .patch(UiPatch.Operation.replace(TraceTableComponent.tableId(sessionId), table)));
    }

    /** A new search starts on page 1 and keeps the sort. */
    @PostMapping("/sessions/{sessionId}/traces/search")
    public ResponseEntity<?> searchTraces(@PathVariable("sessionId") String sessionIdValue,
                                          @RequestBody java.util.Map<String, Object> raw) {
        var form = new ai.mindconnect.chatui.ui.controller.FormBody(raw);
        return tracesTable(sessionIdValue, form.str("q"), 1, form.str("sort"), form.str("dir"));
    }

    /**
     * Each session says which conversation its traces are filed under, so no
     * conversation directory on disk is scanned.
     */
    private List<LlmCallTraceHeader> loadTraceHeaders(SessionId sessionId) {
        List<LlmCallTraceHeader> traces = new java.util.ArrayList<>();
        for (SessionId sid : collectSessionTree(sessionId)) {
            try {
                traces.addAll(traceRepository.findHeadersBySession(sid));
            } catch (Exception e) {
                log.warn("Failed to load traces for session {}: {}", sid, e.getMessage());
            }
        }
        return traces;
    }

    /**
     * The tool results come from the history of the session that issued the
     * call — for a sub-agent's call that is not the session in the path.
     */
    @GetMapping("/sessions/{sessionId}/traces/{traceId}")
    public ResponseEntity<?> getTrace(@PathVariable("sessionId") String sessionIdValue,
                                      @PathVariable("traceId") String traceIdValue) {
        if (traceRepository == null) {
            return ResponseEntity.status(503).body("LLM call trace persistence is not enabled");
        }
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (accessible(sessionId).isEmpty()) return ResponseEntity.notFound().build();
        return traceRepository.findById(TraceId.of(traceIdValue))
                // A call of another session is not one of this session's, whatever its id says.
                .filter(trace -> trace.context() == null || trace.context().sessionId() == null
                        || collectSessionTree(sessionId).contains(trace.context().sessionId()))
                .map(trace -> {
                    SessionId owner = trace.context() != null && trace.context().sessionId() != null
                            ? trace.context().sessionId() : sessionId;
                    List<ManagedMessage> history;
                    try {
                        history = sessionManagement.messages(owner);
                    } catch (Exception e) {
                        log.warn("Failed to load history for session {}: {}", owner, e.getMessage());
                        history = List.of();
                    }
                    var card = new RoundtripCardComponent(trace,
                            RoundtripCardComponent.indexToolResults(history), json);
                    var dlg = UiDialog.of(card.title(), null, card.render());
                    dlg.setId(TRACE_DIALOG_ID);
                    dlg.withCssClass("sui-dialog--wide");
                    return ResponseEntity.ok(UiPatch.of()
                            .patch(UiPatch.Operation.remove(TRACE_DIALOG_ID))
                            .patch(UiPatch.Operation.append("sui-dialogs", dlg)));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** The checklist the LLM is fed via {@code todo_list_md}. */
    @GetMapping("/sessions/{sessionId}/todos")
    public ResponseEntity<?> getTodos(@PathVariable("sessionId") String sessionIdValue,
                                      @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        return accessible(sessionId)
                .<ResponseEntity<?>>map(session -> {
                    var list = todoListService.load(sessionId);
                    var page = new TodosPage(sessionId, agentNameOf(session), list).render();
                    if (dialog) return sessionDialog(sessionId, "Todos", page);
                    return ResponseEntity.<UiPage>ok(page);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/sessions/{sessionId}/todos")
    public ResponseEntity<?> clearTodos(@PathVariable("sessionId") String sessionIdValue) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (accessible(sessionId).isEmpty()) return ResponseEntity.notFound().build();
        todoListService.clear(sessionId);
        return getTodos(sessionIdValue, false);
    }

    /** Root first, then breadth-first through the sub-agents. */
    private List<SessionId> collectSessionTree(SessionId rootSessionId) {
        List<SessionId> ordered = new java.util.ArrayList<>();
        java.util.ArrayDeque<SessionId> frontier = new java.util.ArrayDeque<>();
        java.util.Set<SessionId> visited = new java.util.HashSet<>();
        frontier.add(rootSessionId);
        while (!frontier.isEmpty()) {
            SessionId current = frontier.poll();
            if (!visited.add(current)) continue;
            ordered.add(current);
            try {
                for (ManagedSession sub : sessionManagement.children(current)) {
                    frontier.add(sub.id());
                }
            } catch (Exception e) {
                log.warn("Failed to list sub-sessions of {}: {}", current, e.getMessage());
            }
        }
        return ordered;
    }
}