package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.route.SessionRoutes;
import ai.mindconnect.agent.admin.ui.service.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.service.SessionUiService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * A session's memory and traces over HTTP; {@link SessionUiService} and {@link SessionTraceUiService} do the work.
 * They stay controllers because what the dialogs cannot show now is answered with 503 and an action that failed
 * with 500, both with the reason as the body, which an endpoint cannot answer ({@link UiServiceAdvice}). The todos
 * are an endpoint of {@link SessionUiService}.
 */
@RestController
@RequestMapping(SessionRoutes.API)
public class SessionUiController {

    private final SessionUiService service;
    private final SessionTraceUiService traceService;

    public SessionUiController(SessionUiService service, SessionTraceUiService traceService) {
        this.service = service;
        this.traceService = traceService;
    }

    /** A {@link UiPage} or a {@link UiPatch}. */
    @GetMapping(SessionRoutes.MEMORY)
    public Object getMemory(@PathVariable("sessionId") String sessionIdValue,
                            @RequestParam(value = "seq", required = false) Integer seq,
                            @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        return service.memory(sessionIdValue, seq, dialog);
    }

    @PostMapping(SessionRoutes.COMPRESS_MEMORY)
    public UiPage compressMemory(@PathVariable("sessionId") String sessionIdValue) {
        return service.compressMemory(sessionIdValue);
    }

    /** A {@link UiPage} or a {@link UiPatch}. */
    @GetMapping(SessionRoutes.TRACES)
    public Object getTraces(@PathVariable("sessionId") String sessionIdValue,
                            @RequestParam(value = "dialog", defaultValue = "false") boolean dialog) {
        return traceService.traces(sessionIdValue, dialog);
    }

    @GetMapping(SessionRoutes.TRACES_TABLE)
    public UiPatch tracesTable(@PathVariable("sessionId") String sessionIdValue,
                               @RequestParam(value = "q", required = false) String q,
                               @RequestParam(value = "page", required = false) Integer page,
                               @RequestParam(value = "sort", required = false) String sort,
                               @RequestParam(value = "dir", required = false) String dir) {
        return traceService.tracesTable(sessionIdValue, q, page, sort, dir);
    }

    @PostMapping(SessionRoutes.SEARCH_TRACES)
    public UiPatch searchTraces(@PathVariable("sessionId") String sessionIdValue,
                                @RequestBody Map<String, Object> raw) {
        return traceService.searchTraces(sessionIdValue, raw);
    }

    @GetMapping(SessionRoutes.TRACE)
    public UiPatch getTrace(@PathVariable("sessionId") String sessionIdValue,
                            @PathVariable("traceId") String traceIdValue) {
        return traceService.trace(sessionIdValue, traceIdValue);
    }
}
