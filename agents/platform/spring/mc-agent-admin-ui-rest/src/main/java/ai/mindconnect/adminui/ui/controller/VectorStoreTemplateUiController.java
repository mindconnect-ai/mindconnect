package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.VectorStoreRoutes;
import ai.mindconnect.adminui.ui.service.VectorStoreTemplateUiService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The templates tab of the vector stores screen over HTTP; {@link VectorStoreTemplateUiService} does the work. */
@RestController
@RequestMapping(VectorStoreRoutes.TEMPLATES)
public class VectorStoreTemplateUiController {

    private final VectorStoreTemplateUiService service;

    public VectorStoreTemplateUiController(VectorStoreTemplateUiService service) {
        this.service = service;
    }

    @GetMapping(VectorStoreRoutes.NEW)
    public UiPage newTemplate() {
        return service.newForm();
    }

    @GetMapping(VectorStoreRoutes.EDIT)
    public UiPage editTemplate(@PathVariable String name) {
        return service.editForm(name);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PostMapping
    public Object saveTemplate(@RequestBody Map<String, Object> raw) {
        return service.save(raw);
    }

    @DeleteMapping(VectorStoreRoutes.NAMED)
    public UiPage deleteTemplate(@PathVariable String name) {
        return service.delete(name);
    }
}
