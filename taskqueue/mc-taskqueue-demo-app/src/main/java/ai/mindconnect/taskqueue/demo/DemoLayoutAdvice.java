package ai.mindconnect.taskqueue.demo;

import ai.mindconnect.ui.model.UiHeader;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Wraps every full {@link UiPage} with the app chrome: a header with brand and
 * two nav links (Board, New Task). Skips {@code UiPatch} responses (not matched
 * by {@code supports}), dialog pages, and already-wrapped pages.
 */
@ControllerAdvice(basePackages = "ai.mindconnect.taskqueue.demo")
public class DemoLayoutAdvice implements ResponseBodyAdvice<Object> {

    private static final String LAYOUT_ID = "taskqueue-demo-layout";

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        Class<?> type = returnType.getParameterType();
        if (UiPage.class.isAssignableFrom(type)) {
            return true;
        }
        if (ResponseEntity.class.isAssignableFrom(type)) {
            return returnType.getGenericParameterType().getTypeName().contains(UiPage.class.getName());
        }
        return false;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof UiPage page)) {
            return body;
        }
        if (page.getDialogs() != null && !page.getDialogs().isEmpty()) {
            return page; // modals render over the current page, no header
        }
        UiNode root = page.getNode();
        if (root != null && LAYOUT_ID.equals(root.getId())) {
            return page; // already wrapped
        }
        return withLayout(page);
    }

    /**
     * The wrapped page keeps its navigate target, toasts, dialogs and — critically —
     * its active streams, or the client's stream resume would silently break.
     */
    private static UiPage withLayout(UiPage page) {
        var wrapped = UiStack.of(LAYOUT_ID)
                .child(buildHeader(page.getNavigate()))
                .child(page.getNode());
        var result = UiPage.of(page.getNavigate(), wrapped);
        result.setToasts(page.getToasts());
        result.setDialogs(page.getDialogs());
        result.setActiveStreams(page.getActiveStreams());
        return result;
    }

    private static UiHeader buildHeader(String navigate) {
        return UiHeader.of("Task Queue Demo")
                .brandHref("/tasks")
                .extra(navLink("nav-board", "/tasks", "Board", navigate))
                .extra(navLink("nav-new-task", "/tasks/new", "New Task", navigate));
    }

    private static UiLink navLink(String id, String href, String label, String navigate) {
        var link = UiLink.of(id, href, label);
        if (href.equals(navigate)) {
            link.withCssClass("active");
        }
        return link;
    }
}
