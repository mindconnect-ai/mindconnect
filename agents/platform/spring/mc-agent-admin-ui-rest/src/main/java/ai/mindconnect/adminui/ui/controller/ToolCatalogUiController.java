package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.ToolCatalogRoutes;
import ai.mindconnect.adminui.ui.service.ToolCatalogUiService;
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

/** The tool catalog over HTTP; {@link ToolCatalogUiService} does the work. */
@RestController
@RequestMapping(ToolCatalogRoutes.API)
public class ToolCatalogUiController {

    private final ToolCatalogUiService service;

    public ToolCatalogUiController(ToolCatalogUiService service) {
        this.service = service;
    }

    @GetMapping
    public UiPage list(@RequestParam(required = false) String q) {
        return service.list(q);
    }

    @PostMapping(ToolCatalogRoutes.SEARCH)
    public UiPage search(@RequestBody Map<String, Object> raw) {
        return service.search(raw);
    }

    @GetMapping(ToolCatalogRoutes.TEST)
    public UiPatch testDialog(@PathVariable String name) {
        return service.testDialog(name);
    }

    @PostMapping(ToolCatalogRoutes.TEST)
    public UiPatch runTest(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return service.runTest(name, raw);
    }

    @GetMapping(ToolCatalogRoutes.SETTINGS)
    public UiPatch settingsDialog(@PathVariable String name) {
        return service.settingsDialog(name);
    }

    @PostMapping(ToolCatalogRoutes.SETTINGS)
    public UiPatch saveSettings(@PathVariable String name, @RequestBody Map<String, Object> raw) {
        return service.saveSettings(name, raw);
    }

    @DeleteMapping(ToolCatalogRoutes.SETTINGS)
    public UiPatch resetSettings(@PathVariable String name) {
        return service.resetSettings(name);
    }

    @PostMapping(ToolCatalogRoutes.CLOSE_SETTINGS_DIALOG)
    public UiPatch closeSettingsDialog() {
        return service.closeSettingsDialog();
    }

    @PostMapping(ToolCatalogRoutes.CLOSE_TEST_DIALOG)
    public UiPatch closeTestDialog() {
        return service.closeTestDialog();
    }
}
