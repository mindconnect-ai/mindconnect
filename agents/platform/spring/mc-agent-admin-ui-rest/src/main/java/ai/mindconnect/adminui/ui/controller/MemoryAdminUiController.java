package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.MemoryAdminRoutes;
import ai.mindconnect.adminui.ui.service.MemoryAdminUiService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The admin's view of the users' memory over HTTP; {@link MemoryAdminUiService} does the work. */
@RestController
@RequestMapping(MemoryAdminRoutes.API)
public class MemoryAdminUiController {

    private final MemoryAdminUiService service;

    public MemoryAdminUiController(MemoryAdminUiService service) {
        this.service = service;
    }

    @GetMapping
    public UiPage list(@RequestParam(value = "user", required = false) String user,
                       @RequestParam(value = "agent", required = false) String agent) {
        return service.list(user, agent);
    }

    @PostMapping(MemoryAdminRoutes.SEARCH)
    public UiPage search(@RequestBody Map<String, Object> raw) {
        return service.search(raw);
    }

    @GetMapping(MemoryAdminRoutes.ROW)
    public UiPatch view(@PathVariable("row") String row) {
        return service.view(row);
    }

    @DeleteMapping(MemoryAdminRoutes.ROW)
    public UiPatch delete(@PathVariable("row") String row,
                          @RequestParam(value = "agent", required = false) String agent) {
        return service.delete(row, agent);
    }
}
