package ai.mindconnect.adminui.ui;

import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Wraps every full {@link UiPage} returned by an admin controller with the
 * shared layout, in one place, so controllers stay free of layout and no page
 * is forgotten. Patches, pages without a node (dialogs only) and pages already
 * wrapped pass through; a page with a node is a screen even when it opens a dialog.
 */
@ControllerAdvice(basePackages = {"ai.mindconnect.adminui.ui.controller",
        "ai.mindconnect.chatui.ui.controller", "ai.mindconnect.workflow.admin",
        "ai.mindconnect.mcp.gateway.admin.ui", "ai.mindconnect.agent.registry.admin.ui"})
public class AdminLayoutAdvice implements ResponseBodyAdvice<Object> {

    /** Root-node id used by {@link AdminLayout#withLayout}; marks a wrapped page. */
    static final String LAYOUT_ID = "admin-layout";

    private final AdminLayoutFactory layoutFactory;

    public AdminLayoutAdvice(AdminLayoutFactory layoutFactory) {
        this.layoutFactory = layoutFactory;
    }

    /**
     * Decided on the body, not the declared return type: a save answers a page
     * or a patch and is declared {@code ResponseEntity<?>}.
     */
    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends org.springframework.http.converter.HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends org.springframework.http.converter.HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof UiPage page)) {
            return body;
        }
        UiNode root = page.getNode();
        if (root == null || LAYOUT_ID.equals(root.getId())) {
            return page;
        }
        return layoutFactory.current().withLayout(page);
    }

}
