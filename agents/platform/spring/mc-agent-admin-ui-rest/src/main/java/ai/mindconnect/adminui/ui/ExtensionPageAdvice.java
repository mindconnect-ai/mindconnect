package ai.mindconnect.adminui.ui;

import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Wraps the pages of extensions in the admin shell. An extension's controller
 * lives in a package the host does not know, so this goes by the route its
 * manifest names; an API route ({@code /api/<id>/**}) is not a screen.
 */
@ControllerAdvice
public class ExtensionPageAdvice implements ResponseBodyAdvice<Object> {

    private final AdminLayoutFactory layoutFactory;
    private final ExtensionService extensionService;

    public ExtensionPageAdvice(AdminLayoutFactory layoutFactory, ExtensionService extensionService) {
        this.layoutFactory = layoutFactory;
        this.extensionService = extensionService;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof UiPage page)) return body;
        // As AdminLayoutAdvice: a page that opens a dialog is still a screen.
        UiNode root = page.getNode();
        if (root == null || AdminLayoutAdvice.LAYOUT_ID.equals(root.getId())) return page;
        if (extensionService.pageOwner(request.getURI().getPath()).isEmpty()) return page;
        return layoutFactory.current().withLayout(page);
    }
}
