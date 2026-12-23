package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiRouter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.http.CookieSameSite;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.ext.web.handler.SessionHandler;
import io.vertx.ext.web.sstore.LocalSessionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Mounts the routes of a {@link UiRouter} on a Vert.x Web router, as one catch-all route: a call
 * the {@link UiRouter} has no route for is passed on, so static files and the host's other routes
 * are served beside it. A matched call gets a session and its body read, and is answered on a
 * worker thread, since endpoints block.
 */
public final class UiRouterVertxAdapter {

    private static final Logger log = LoggerFactory.getLogger(UiRouterVertxAdapter.class);
    private static final String MATCHED = UiRouterVertxAdapter.class.getName() + ".matched";
    private static final List<String> FORM_VERBS = List.of("DELETE", "PUT", "PATCH");

    private final UiRouter router;
    private final VertxUiRequestReader reader;
    private final VertxUiResponseWriter writer;
    private final List<VertxUiInterceptor> interceptors;
    private final long maxBodySize;
    private final Path uploads;

    /**
     * @param maxBodySize the most bytes a call may send, -1 for no limit; a larger one reaches its
     *                    endpoint as a request that is too large, so the endpoint's screen can say so
     * @param uploads     where uploaded files wait until their call is answered
     */
    public UiRouterVertxAdapter(UiRouter router, ObjectMapper mapper, List<VertxUiRequestCustomizer> customizers,
                                List<VertxUiInterceptor> interceptors, long maxBodySize, Path uploads) {
        this.router = router;
        this.reader = new VertxUiRequestReader(mapper, customizers);
        this.writer = new VertxUiResponseWriter(mapper);
        this.interceptors = List.copyOf(interceptors);
        this.maxBodySize = maxBodySize;
        this.uploads = uploads;
    }

    public void mountOn(Vertx vertx, Router http) {
        SessionHandler session = SessionHandler.create(LocalSessionStore.create(vertx))
                .setLazySession(true)
                .setCookieHttpOnlyFlag(true)
                .setCookieSameSite(CookieSameSite.LAX);
        BodyHandler body = BodyHandler.create()
                .setBodyLimit(maxBodySize)
                .setUploadsDirectory(uploads.toString())
                .setDeleteUploadedFilesOnEnd(true);
        // The session first: the local store answers at once, and a call refused as too large keeps its session.
        http.route()
                .handler(this::match)
                .handler(matched(session))
                .handler(matched(body))
                .blockingHandler(matched(context -> answer(context, null)), false)
                .failureHandler(this::answerTooLarge);
    }

    private void match(RoutingContext context) {
        String method = context.request().method().name();
        String path = context.normalizedPath();
        boolean known = router.find(method, path).isPresent()
                || "POST".equals(method) && FORM_VERBS.stream().anyMatch(verb -> router.find(verb, path).isPresent());
        if (known) context.put(MATCHED, Boolean.TRUE);
        context.next();
    }

    private static Handler<RoutingContext> matched(Handler<RoutingContext> handler) {
        return context -> {
            if (context.get(MATCHED) != null) handler.handle(context);
            else context.next();
        };
    }

    /** A body above the limit fails the call before it is read; a route's own endpoint answers that. */
    private void answerTooLarge(RoutingContext context) {
        if (context.statusCode() != 413 || context.get(MATCHED) == null || context.response().headWritten()) {
            context.next();
            return;
        }
        String message = "The request is larger than the " + maxBodySize + " bytes the server takes";
        context.vertx().executeBlocking(() -> {
            answer(context, message);
            return null;
        }, false);
    }

    private void answer(RoutingContext context, String tooLarge) {
        try {
            Optional<UiRequest.Builder> found = router.find(tooLarge == null ? meant(context.request())
                    : context.request().method().name(), context.normalizedPath());
            if (found.isEmpty()) {
                context.next();
                return;
            }
            proceed(context, 0, () -> writer.write(context.response(),
                    router.dispatch(reader.read(context, found.get(), tooLarge))));
        } catch (Exception e) {
            log.error("{} {} failed", context.request().method(), context.normalizedPath(), e);
            if (context.response().headWritten()) context.response().reset();
            else context.response().setStatusCode(500).end();
        }
    }

    private void proceed(RoutingContext context, int at, VertxUiCall call) throws Exception {
        if (at == interceptors.size()) call.proceed();
        else interceptors.get(at).intercept(context, () -> proceed(context, at + 1, call));
    }

    /**
     * The verb that is meant. An HTML form can only POST, so a page without JavaScript sends DELETE,
     * PUT and PATCH as a POST with a hidden field; this is where that is undone.
     */
    private static String meant(HttpServerRequest request) {
        if (request.method() != HttpMethod.POST
                || !VertxUiRequestReader.media(request).equals("application/x-www-form-urlencoded")) {
            return request.method().name();
        }
        String override = request.getFormAttribute(VertxUiRequestReader.METHOD_FIELD);
        String verb = override == null ? "" : override.toUpperCase();
        return FORM_VERBS.contains(verb) ? verb : "POST";
    }
}
