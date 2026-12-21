package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiPage;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Admin UI shell: wraps the screens of extensions, found by the routes their manifests name, in
 * the admin layout.
 */
@ControllerAdvice
public class ExtensionPageLayoutAdvice implements ResponseBodyAdvice<Object> {

    private final AdminLayoutFactory layoutFactory;
    private final ExtensionService extensionService;

    public ExtensionPageLayoutAdvice(AdminUi adminUi, ManagementRuntime runtime) {
        this.layoutFactory = adminUi.shellAdminUi().adminLayoutFactory();
        this.extensionService = runtime.get(ExtensionService.class);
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
        if (!AdminLayoutFactory.isScreen(page)) return page;
        if (extensionService.pageOwner(request.getURI().getPath()).isEmpty()) return page;
        return layoutFactory.wrap(page, UiSession.inMemory());
    }
}
