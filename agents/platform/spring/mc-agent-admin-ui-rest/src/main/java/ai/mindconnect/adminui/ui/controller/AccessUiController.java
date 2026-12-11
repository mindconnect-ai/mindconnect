package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.AccessRoutes;
import ai.mindconnect.adminui.ui.service.AccessUiService;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The access dialog of a definition and the "Access" picker over HTTP; {@link AccessUiService} does the work. */
@RestController
@RequestMapping(AccessRoutes.API)
public class AccessUiController {

    private final AccessUiService service;

    AccessUiController(AccessUiService service) {
        this.service = service;
    }

    @GetMapping(AccessRoutes.DEFINITION)
    public UiPatch dialog(@PathVariable("kind") String kind, @PathVariable("name") String name) {
        return service.dialog(kind, name);
    }

    @PostMapping(AccessRoutes.DEFINITION)
    public UiPatch save(@PathVariable("kind") String kind, @PathVariable("name") String name,
                        @RequestBody Map<String, Object> raw) {
        return service.save(kind, name, raw);
    }

    @PostMapping(AccessRoutes.WHO_FIELD)
    public UiPatch whoField(@RequestBody Map<String, Object> raw) {
        return service.whoField(raw);
    }

    @PostMapping(AccessRoutes.CLOSE_DIALOG)
    public UiPatch closeDialog() {
        return service.closeDialog();
    }
}
