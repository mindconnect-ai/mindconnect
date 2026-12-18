package ai.mindconnect.agent.admin.ui.rest.web;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.ui.model.UiPage;

/**
 * Admin UI shell: wraps every full page the workflow admin's Spring controller answers in the admin
 * layout; patches pass through.
 */
@ControllerAdvice(basePackages = "ai.mindconnect.workflow.admin")
public class WorkflowAdminLayoutAdvice implements ResponseBodyAdvice<Object> {

    private final AdminLayoutFactory layoutFactory;

    public WorkflowAdminLayoutAdvice(AdminUi adminUi) {
        this.layoutFactory = adminUi.shellAdminUi().adminLayoutFactory();
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        return body instanceof UiPage page ? layoutFactory.wrap(page) : body;
    }
}
