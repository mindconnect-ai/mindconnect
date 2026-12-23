package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.endpoint.UiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.http.HttpServerResponse;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.TreeMap;

/** Writes each kind of {@link UiResponse} to a Vert.x response; called on a worker thread, a file is written blocking. */
final class VertxUiResponseWriter {

    private static final String JSON = "application/json";

    private final ObjectMapper mapper;

    VertxUiResponseWriter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    void write(HttpServerResponse http, UiResponse response) throws Exception {
        switch (response) {
            case UiResponse.WithHeaders with -> {
                var headers = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
                headers.putAll(with.headers());
                if (with.caching() != null && !headers.containsKey("Cache-Control")) {
                    headers.put("Cache-Control", (with.caching().forEveryone() ? "public" : "private")
                            + ", max-age=" + with.caching().duration().toSeconds());
                }
                with.cookies().forEach(cookie -> http.headers().add("Set-Cookie", setCookie(cookie)));
                // The inner answer sets only its content headers, so the endpoint's own may go first and still win.
                write(new EndpointHeaders(http, headers), with.response());
            }
            default -> write(new EndpointHeaders(http, new TreeMap<>()), response);
        }
    }

    /** A response and the headers its endpoint named, which are set after the writer's own so that they win. */
    private record EndpointHeaders(HttpServerResponse http, TreeMap<String, String> headers) {

        HttpServerResponse status(int status) {
            headers.forEach(http::putHeader);
            return http.setStatusCode(status);
        }
    }

    private void write(EndpointHeaders to, UiResponse response) throws Exception {
        HttpServerResponse http = to.http();
        switch (response) {
            case UiResponse.WithHeaders with -> throw new IllegalStateException("Headers within headers: " + with);
            case UiResponse.Page page -> text(to, 200, JSON, mapper.writeValueAsString(page.page()));
            case UiResponse.Patch patch -> text(to, 200, JSON, mapper.writeValueAsString(patch.patch()));
            case UiResponse.Text text -> text(to, 200, textType(text.contentType()), text.text() == null ? "" : text.text());
            case UiResponse.NotFound notFound -> reason(to, 404, notFound.message(), notFound.contentType());
            case UiResponse.TooLarge tooLarge -> reason(to, 413, tooLarge.message(), tooLarge.contentType());
            case UiResponse.Unavailable unavailable -> reason(to, 503, unavailable.message(), unavailable.contentType());
            case UiResponse.Failed failed -> reason(to, 500, failed.message(), failed.contentType());
            case UiResponse.Forbidden forbidden -> reason(to, 403, forbidden.message(), forbidden.contentType());
            case UiResponse.Unauthorized unauthorized -> reason(to, 401, unauthorized.message(), unauthorized.contentType());
            case UiResponse.Invalid invalid -> reason(to, 400, invalid.message(), invalid.contentType());
            case UiResponse.Navigate navigate -> {
                http.putHeader("Location", navigate.url());
                // 303, so the browser and fetch() follow with a GET whatever the verb was.
                to.status(303).end();
            }
            case UiResponse.Done done -> to.status(204).end();
            case UiResponse.Json json -> text(to, 200, JSON, mapper.writeValueAsString(json.value()));
            case UiResponse.File file -> file(to, file);
            case UiResponse.Stream stream -> stream(to, stream);
        }
    }

    private static void file(EndpointHeaders to, UiResponse.File file) throws Exception {
        HttpServerResponse http = to.http();
        http.putHeader("Content-Type", readable(file.contentType()) ? file.contentType() : "application/octet-stream");
        http.putHeader("Content-Disposition", (file.attachment() ? "attachment" : "inline") + "; filename*=UTF-8''"
                + URLEncoder.encode(file.name(), StandardCharsets.UTF_8).replace("+", "%20"));
        // The type is the one the endpoint named: a browser must not guess another from the bytes.
        http.putHeader("X-Content-Type-Options", "nosniff");
        if (file.size() >= 0) http.putHeader("Content-Length", Long.toString(file.size()));
        else http.setChunked(true);
        to.status(200);
        if (file.size() != 0) file.content().writeTo(new ResponseOutputStream(http));
        http.end();
    }

    private static void stream(EndpointHeaders to, UiResponse.Stream stream) {
        HttpServerResponse http = to.http();
        http.putHeader("Content-Type", "text/event-stream");
        http.putHeader("Cache-Control", "no-cache");
        if (stream.channelId() != null) http.putHeader("Sui-Stream-Channel", stream.channelId());
        if (stream.label() != null) http.putHeader("Sui-Stream-Label", stream.label());
        if (stream.returnHref() != null) http.putHeader("Sui-Stream-Return-Href", stream.returnHref());
        http.setChunked(true);
        to.status(200);
        var sink = new VertxUiEventSink(http);
        http.closeHandler(gone -> sink.close());
        // Sent at once, so the client has the headers and knows the stream is open before the first event.
        http.write(UiEventSink.HEARTBEAT_FRAME);
        stream.open().accept(sink);
    }

    /** A status with its reason, plain text unless it names a type; with no reason, a status and nothing else. */
    private static void reason(EndpointHeaders to, int status, String message, String contentType) {
        if (message == null || message.isEmpty()) to.status(status).end();
        else text(to, status, textType(contentType), message);
    }

    private static void text(EndpointHeaders to, int status, String contentType, String text) {
        to.http().putHeader("Content-Type", contentType);
        to.status(status).end(text);
    }

    /** Whether a content type reads as {@code type/subtype}, with or without parameters. */
    private static boolean readable(String contentType) {
        return contentType != null && contentType.matches("[\\w!#$&^.+-]+/[\\w!#$&^.+*-]+\\s*(;.*)?");
    }

    /** The content type of a text answer: plain when it names none, and always UTF-8, which is what is written. */
    private static String textType(String contentType) {
        String type = readable(contentType) ? contentType.split(";", 2)[0].strip() : "text/plain";
        return type + "; charset=utf-8";
    }

    private static String setCookie(UiResponse.Cookie cookie) {
        var header = new StringBuilder(cookie.name()).append('=').append(cookie.value())
                .append("; Path=").append(cookie.path() == null ? "/" : cookie.path());
        if (cookie.maxAge() != null) header.append("; Max-Age=").append(cookie.maxAge().toSeconds());
        if (cookie.httpOnly()) header.append("; HttpOnly");
        if (cookie.secure()) header.append("; Secure");
        if (cookie.sameSite() != null) header.append("; SameSite=").append(cookie.sameSite());
        return header.toString();
    }
}
