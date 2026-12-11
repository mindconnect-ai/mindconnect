package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.api.rest.controller.UploadLimitAdvice;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * An upload above the multipart limits, as the UI shows it: a toast that names
 * the limits. The client applies a {@link UiPatch} only from a 2xx response, so
 * UI routes answer 200; the API routes ({@code /api/**}) keep their 413.
 *
 * <p>Highest precedence: the exception is thrown before any controller is
 * chosen, so a package-restricted advice would not apply to it.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UploadLimitUiAdvice {

    private final MultipartProperties multipart;
    private final UploadLimitAdvice api;

    public UploadLimitUiAdvice(MultipartProperties multipart, UploadLimitAdvice api) {
        this.multipart = multipart;
        this.api = api;
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> tooLarge(MaxUploadSizeExceededException e, HttpServletRequest request) {
        if (isApiRoute(request)) return api.tooLarge(e);
        return ResponseEntity.ok(UiPatch.of().toast(
                UiToast.error(UploadLimitAdvice.message(multipart)).title("Upload failed").sticky()));
    }

    static boolean isApiRoute(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return path.startsWith("/api/");
    }
}
