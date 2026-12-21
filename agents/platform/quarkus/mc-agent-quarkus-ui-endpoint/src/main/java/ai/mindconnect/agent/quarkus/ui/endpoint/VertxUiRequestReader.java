package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.HostAndPort;
import io.vertx.ext.web.FileUpload;
import io.vertx.ext.web.RoutingContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads a {@link UiRequest} out of a Vert.x routing context whose body the body handler has read. */
final class VertxUiRequestReader {

    /** The field a form without JavaScript names the verb it means in; an HTML form can only POST. */
    static final String METHOD_FIELD = "_method";

    private final ObjectMapper mapper;
    private final List<VertxUiRequestCustomizer> customizers;

    VertxUiRequestReader(ObjectMapper mapper, List<VertxUiRequestCustomizer> customizers) {
        this.mapper = mapper;
        this.customizers = List.copyOf(customizers);
    }

    /** @param tooLarge why the body was refused unread, or null when it was read */
    UiRequest read(RoutingContext context, UiRequest.Builder builder, String tooLarge) {
        HttpServerRequest http = context.request();
        HostAndPort authority = http.authority();
        builder.headers(values(http.headers()))
                .host(authority == null ? null : authority.host())
                .session(new VertxUiSession(context))
                .mapper(mapper);
        String language = http.getHeader("Accept-Language");
        if (language != null && !language.isBlank()) {
            builder.locale(Locale.forLanguageTag(language.split("[,;]")[0].trim()));
        }
        Map<String, List<String>> query = values(context.queryParams());
        String media = media(http);
        if (tooLarge != null) {
            builder.query(query).tooLarge(tooLarge);
        } else if (media.equals("application/x-www-form-urlencoded") || media.equals("multipart/form-data")) {
            // A form's fields and the query are one set of parameters, as a servlet container hands them out.
            Map<String, List<String>> parameters = new LinkedHashMap<>(query);
            values(http.formAttributes()).forEach((name, all) ->
                    parameters.computeIfAbsent(name, n -> new ArrayList<>()).addAll(all));
            parameters.remove(METHOD_FIELD);
            builder.query(parameters).fields(parameters);
            if (media.equals("multipart/form-data")) builder.uploads(uploads(context));
        } else {
            builder.query(query);
            if (media.equals("application/json") || media.endsWith("+json")) {
                String json = context.body().asString();
                builder.json(json == null ? "" : json);
            }
        }
        for (VertxUiRequestCustomizer customizer : customizers) {
            customizer.customize(context, builder);
        }
        return builder.build();
    }

    /** The content type a request names, without its parameters, in lower case; empty when it names none. */
    static String media(HttpServerRequest http) {
        String contentType = http.getHeader("Content-Type");
        return contentType == null ? "" : contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
    }

    private static List<UiUploadedFile> uploads(RoutingContext context) {
        var files = new ArrayList<UiUploadedFile>();
        for (FileUpload upload : context.fileUploads()) {
            Path stored = Path.of(upload.uploadedFileName());
            files.add(new UiUploadedFile(upload.name(), upload.fileName(), upload.contentType(), upload.size(),
                    () -> Files.newInputStream(stored)));
        }
        return files;
    }

    private static Map<String, List<String>> values(MultiMap all) {
        var values = new LinkedHashMap<String, List<String>>();
        for (String name : all.names()) {
            values.put(name, new ArrayList<>(all.getAll(name)));
        }
        return values;
    }
}
