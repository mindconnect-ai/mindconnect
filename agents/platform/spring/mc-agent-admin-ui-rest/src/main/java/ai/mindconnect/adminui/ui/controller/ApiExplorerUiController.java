package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.ui.model.UiIFrame;
import ai.mindconnect.ui.model.UiPage;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The "API" section: the runtime's REST API in the bundled Swagger UI, embedded
 * so it lives inside the admin shell instead of being a bare page.
 */
@RestController
@RequestMapping("/admin/api/api-explorer")
public class ApiExplorerUiController {

    @GetMapping
    public UiPage view() {
        UiIFrame frame = UiIFrame.of("api-explorer", "/swagger-ui/index.html")
                .title("REST API explorer");
        frame.withCssClass("app-fill-frame");
        return UiPage.of("/admin/api-explorer", frame);
    }
}
