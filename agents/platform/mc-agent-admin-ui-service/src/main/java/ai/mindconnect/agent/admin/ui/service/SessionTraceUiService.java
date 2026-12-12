package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiPath;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.service.CallerSessionAccess;
import ai.mindconnect.agent.admin.service.SessionCostService;
import ai.mindconnect.agent.admin.ui.component.RoundtripCardComponent;
import ai.mindconnect.agent.admin.ui.component.TraceTableComponent;
import ai.mindconnect.agent.admin.ui.page.TraceListPage;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A session's LLM call traces: the list, its table and one call, those of its sub-agents included. Only for the
 * session's owner and an admin of its namespace: any other session is not found. Without trace persistence every
 * answer is refused as {@link SessionUiService#UNAVAILABLE}.
 */
@UiEndpoint(name = "SessionTrace", value = "/admin/api/sessions/{sessionId}/traces",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionTraceUiService {

    /** DOM id of the per-call dialog; one open at a time, re-opening replaces it. */
    static final String TRACE_DIALOG_ID = "trace-dialog";

    private static final Logger log = LoggerFactory.getLogger(SessionTraceUiService.class);

    private final SessionManagement sessionManagement;
    /** Empty where trace persistence is disabled. */
    private final Supplier<Optional<LlmCallTraceRepository>> traceRepository;
    private final ObjectMapper json;
    private final SessionCostService sessionCostService;
    /** Whether the caller may look into a session: its owner or an admin of its namespace. */
    private final CallerSessionAccess sessionAccess;

    public SessionTraceUiService(PluginRegistry registry, Supplier<Optional<LlmCallTraceRepository>> traceRepository,
                                 SessionCostService sessionCostService, CallerSessionAccess sessionAccess) {
        this.sessionManagement = registry.get(SessionManagement.class);
        this.traceRepository = traceRepository;
        this.json = registry.get(ObjectMapper.class);
        this.sessionCostService = sessionCostService;
        this.sessionAccess = sessionAccess;
    }

    /** Headers only: the payloads are loaded per row by {@link #trace}. Page or patch. */
    @UiGet
    public UiResponse traces(@UiPath("sessionId") String sessionIdValue, @UiQuery boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        LlmCallTraceRepository repository = traceRepository();
        ManagedSession session = accessible(sessionId);
        List<LlmCallTraceHeader> traces = loadTraceHeaders(repository, sessionId);
        String agentName = sessionManagement.findAgent(session.id()).map(AgentDefinition::name).orElse("(no agent)");
        var page = new TraceListPage(sessionId, agentName, traces, sessionCostService.costOfCalls(traces));
        if (dialog) return UiResponse.patch(SessionUiService.sessionDialog("Traces", page.render()));
        return UiResponse.page(page.render());
    }

    /** A patch of the table alone, so the dialog it sits in stays open. */
    @UiGet("/table")
    public UiPatch tracesTable(@UiPath("sessionId") String sessionIdValue, @UiQuery String q, @UiQuery Integer page,
                               @UiQuery String sort, @UiQuery String dir) {
        LlmCallTraceRepository repository = traceRepository();
        SessionId sessionId = SessionId.of(sessionIdValue);
        accessible(sessionId);
        var query = TraceTableComponent.Query.of(q, page, sort, dir);
        List<LlmCallTraceHeader> traces = loadTraceHeaders(repository, sessionId);
        var table = new TraceTableComponent(sessionId, traces, query).costs(sessionCostService.costOfCalls(traces))
                .render();
        return UiPatch.of().patch(UiPatch.Operation.replace(TraceTableComponent.tableId(sessionId), table));
    }

    /** A new search starts on page 1 and keeps the sort. */
    @UiPost("/search")
    public UiPatch searchTraces(@UiPath("sessionId") String sessionIdValue, Map<String, Object> raw) {
        var form = new FormBody(raw);
        return tracesTable(sessionIdValue, form.str("q"), 1, form.str("sort"), form.str("dir"));
    }

    /**
     * The call as a dialog. The tool results come from the history of the session that issued the
     * call — for a sub-agent's call that is not the session in the path.
     */
    @UiGet("/{traceId}")
    public UiPatch trace(@UiPath("sessionId") String sessionIdValue, @UiPath("traceId") String traceIdValue) {
        LlmCallTraceRepository repository = traceRepository();
        SessionId sessionId = SessionId.of(sessionIdValue);
        accessible(sessionId);
        var trace = repository.findById(TraceId.of(traceIdValue))
                // A call of another session is not one of this session's, whatever its id says.
                .filter(t -> t.context() == null || t.context().sessionId() == null
                        || collectSessionTree(sessionId).contains(t.context().sessionId()))
                .orElseThrow(() -> DomainException.notFound("Trace", traceIdValue));
        SessionId owner = trace.context() != null && trace.context().sessionId() != null
                ? trace.context().sessionId() : sessionId;
        List<ManagedMessage> history;
        try {
            history = sessionManagement.getMessages(owner);
        } catch (Exception e) {
            log.warn("Failed to load history for session {}: {}", owner, e.getMessage());
            history = List.of();
        }
        var card = new RoundtripCardComponent(trace, RoundtripCardComponent.indexToolResults(history), json);
        var dlg = UiDialog.of(card.title(), null, card.render());
        dlg.setId(TRACE_DIALOG_ID);
        dlg.withCssClass("sui-dialog--wide");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(TRACE_DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dlg));
    }

    /** A session the caller may not look into is answered like a missing one. */
    private ManagedSession accessible(SessionId sessionId) {
        return sessionAccess.ownedOrAdministered(sessionId)
                .orElseThrow(() -> DomainException.notFound("Session", sessionId.value()));
    }

    private LlmCallTraceRepository traceRepository() {
        return traceRepository.get().orElseThrow(() ->
                new DomainException(SessionUiService.UNAVAILABLE, "LLM call trace persistence is not enabled"));
    }

    /**
     * Each session says which conversation its traces are filed under, so no
     * conversation directory on disk is scanned.
     */
    private List<LlmCallTraceHeader> loadTraceHeaders(LlmCallTraceRepository repository, SessionId sessionId) {
        List<LlmCallTraceHeader> traces = new ArrayList<>();
        for (SessionId sid : collectSessionTree(sessionId)) {
            try {
                traces.addAll(repository.findHeadersBySession(sid));
            } catch (Exception e) {
                log.warn("Failed to load traces for session {}: {}", sid, e.getMessage());
            }
        }
        return traces;
    }

    /** Root first, then breadth-first through the sub-agents; the root alone where the tree cannot be read. */
    private List<SessionId> collectSessionTree(SessionId rootSessionId) {
        List<SessionId> ordered = new ArrayList<>(List.of(rootSessionId));
        try {
            sessionManagement.getDescendantSessions(rootSessionId).forEach(sub -> ordered.add(sub.id()));
        } catch (Exception e) {
            log.warn("Failed to list sub-sessions of {}: {}", rootSessionId, e.getMessage());
        }
        return ordered;
    }
}
