package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.ui.model.UiPage;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Admin UI shell: wraps every full page an admin controller answers in the admin layout; patches
 * pass through.
 */
@ControllerAdvice(basePackages = {"ai.mindconnect.agent.admin.ui.rest",
        "ai.mindconnect.agent.chat.ui.rest", "ai.mindconnect.workflow.admin"})
public class AdminLayoutAdvice implements ResponseBodyAdvice<Object> {

    static final String LAYOUT_ID = "admin-layout";

    private final AdminLayoutFactory layoutFactory;

    public AdminLayoutAdvice(AdminLayoutFactory layoutFactory) {
        this.layoutFactory = layoutFactory;
    }

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends org.springframework.http.converter.HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends org.springframework.http.converter.HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        return body instanceof UiPage page ? layoutFactory.wrap(page) : body;
    }

}
