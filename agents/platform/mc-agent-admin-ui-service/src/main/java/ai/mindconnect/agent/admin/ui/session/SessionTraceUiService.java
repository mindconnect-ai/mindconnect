package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiPath;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.api.service.auth.CallerSessionAccess;
import ai.mindconnect.agent.api.service.SessionCostService;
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
 * Session traces dialog: the list, table and single call of a session's LLM call traces, sub-
 * agents included.
 */
@UiEndpoint(name = "SessionTrace", value = "/admin/api/sessions/{sessionId}/traces",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionTraceUiService {

    static final String TRACE_DIALOG_ID = "trace-dialog";

    private static final Logger log = LoggerFactory.getLogger(SessionTraceUiService.class);

    private final SessionManagement sessionManagement;
    private final Supplier<Optional<LlmCallTraceRepository>> traceRepositoryIfPersisted;
    private final ObjectMapper json;
    private final SessionCostService sessionCostService;
    private final CallerSessionAccess sessionAccess;

    public SessionTraceUiService(PluginRegistry registry, Supplier<Optional<LlmCallTraceRepository>> traceRepositoryIfPersisted,
                                 SessionCostService sessionCostService, CallerSessionAccess sessionAccess) {
        this.sessionManagement = registry.get(SessionManagement.class);
        this.traceRepositoryIfPersisted = traceRepositoryIfPersisted;
        this.json = registry.get(ObjectMapper.class);
        this.sessionCostService = sessionCostService;
        this.sessionAccess = sessionAccess;
    }

    @UiGet
    public UiResponse traces(@UiPath("sessionId") String sessionIdValue, @UiQuery boolean dialog) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        LlmCallTraceRepository repository = traceRepositoryIfPersisted();
        ManagedSession session = ownedOrAdministeredElseNotFound(sessionId);
        List<LlmCallTraceHeader> traces = loadTraceHeaders(repository, sessionId);
        String agentName = sessionManagement.findAgent(session.id()).map(AgentDefinition::name).orElse("(no agent)");
        var page = new TraceListPage(sessionId, agentName, traces, sessionCostService.costOfCalls(traces));
        if (dialog) return UiResponse.patch(SessionUiService.sessionDialog("Traces", page.render()));
        return UiResponse.page(page.render());
    }

    @UiGet("/table")
    public UiPatch tracesTable(@UiPath("sessionId") String sessionIdValue, @UiQuery String q, @UiQuery Integer page,
                               @UiQuery String sort, @UiQuery String dir) {
        LlmCallTraceRepository repository = traceRepositoryIfPersisted();
        SessionId sessionId = SessionId.of(sessionIdValue);
        ownedOrAdministeredElseNotFound(sessionId);
        var query = TraceTableComponent.Query.of(q, page, sort, dir);
        List<LlmCallTraceHeader> traces = loadTraceHeaders(repository, sessionId);
        var table = new TraceTableComponent(sessionId, traces, query).costs(sessionCostService.costOfCalls(traces))
                .render();
        return UiPatch.of().patch(UiPatch.Operation.replace(TraceTableComponent.tableId(sessionId), table));
    }

    @UiPost("/search")
    public UiPatch searchTraces(@UiPath("sessionId") String sessionIdValue, Map<String, Object> raw) {
        var form = new FormBody(raw);
        return tracesTable(sessionIdValue, form.str("q"), 1, form.str("sort"), form.str("dir"));
    }

    @UiGet("/{traceId}")
    public UiPatch trace(@UiPath("sessionId") String sessionIdValue, @UiPath("traceId") String traceIdValue) {
        LlmCallTraceRepository repository = traceRepositoryIfPersisted();
        SessionId sessionId = SessionId.of(sessionIdValue);
        ownedOrAdministeredElseNotFound(sessionId);
        var trace = repository.findById(TraceId.of(traceIdValue))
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
        return DialogPatch.openWide(TRACE_DIALOG_ID, card.title(), card.render());
    }

    private ManagedSession ownedOrAdministeredElseNotFound(SessionId sessionId) {
        return sessionAccess.ownedOrAdministered(sessionId)
                .orElseThrow(() -> DomainException.notFound("Session", sessionId.value()));
    }

    private LlmCallTraceRepository traceRepositoryIfPersisted() {
        return traceRepositoryIfPersisted.get().orElseThrow(() ->
                new DomainException(SessionUiService.UNAVAILABLE, "LLM call trace persistence is not enabled"));
    }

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
