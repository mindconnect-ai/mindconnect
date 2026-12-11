package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.VectorStoreRoutes;
import ai.mindconnect.adminui.ui.service.VectorIndexUiService;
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

/** The indexes tab of the vector stores screen over HTTP; {@link VectorIndexUiService} does the work. */
@RestController
@RequestMapping(VectorStoreRoutes.INDEXES)
public class VectorIndexUiController {

    private final VectorIndexUiService service;

    public VectorIndexUiController(VectorIndexUiService service) {
        this.service = service;
    }

    @GetMapping(VectorStoreRoutes.NEW)
    public UiPage newIndex() {
        return service.newForm();
    }

    @GetMapping(VectorStoreRoutes.EDIT)
    public UiPage editIndex(@PathVariable String name) {
        return service.editForm(name);
    }

    @PostMapping(VectorStoreRoutes.KIND_FIELDS)
    public UiPatch indexKindFields(@RequestBody Map<String, Object> raw) {
        return service.kindFields(raw);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PostMapping
    public Object saveIndex(@RequestBody Map<String, Object> raw) {
        return service.save(raw);
    }

    @DeleteMapping(VectorStoreRoutes.NAMED)
    public UiPage deleteIndex(@PathVariable String name) {
        return service.delete(name);
    }
}
