package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.NamespaceGroupRoutes;
import ai.mindconnect.adminui.ui.service.NamespaceGroupUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The groups of a namespace on the namespaces screen over HTTP; {@link NamespaceGroupUiService} does the work. */
@RestController
@RequestMapping(NamespaceGroupRoutes.API)
public class NamespaceGroupUiController {

    private final NamespaceGroupUiService service;

    public NamespaceGroupUiController(NamespaceGroupUiService service) {
        this.service = service;
    }

    @GetMapping(NamespaceGroupRoutes.NEW)
    public UiPatch newGroup(@CurrentUser UserId me, @PathVariable("id") String id) {
        return service.newGroup(me, id);
    }

    @GetMapping(NamespaceGroupRoutes.EDIT)
    public UiPatch edit(@CurrentUser UserId me, @PathVariable("id") String id, @PathVariable("group") String group) {
        return service.edit(me, id, group);
    }

    @PostMapping
    public UiPatch save(@CurrentUser UserId me, @PathVariable("id") String id, @RequestBody Map<String, Object> raw) {
        return service.save(me, id, raw);
    }

    @DeleteMapping(NamespaceGroupRoutes.GROUP)
    public UiPatch delete(@CurrentUser UserId me, @PathVariable("id") String id, @PathVariable("group") String group) {
        return service.delete(me, id, group);
    }

    @PostMapping(NamespaceGroupRoutes.CLOSE_DIALOG)
    public UiPatch closeDialog() {
        return service.closeDialog();
    }
}
