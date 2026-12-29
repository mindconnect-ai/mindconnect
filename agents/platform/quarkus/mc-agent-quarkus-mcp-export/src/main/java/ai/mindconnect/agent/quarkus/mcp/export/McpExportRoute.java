package ai.mindconnect.agent.quarkus.mcp.export;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.quarkus.namespace.ScopeBindingInterceptor;
import ai.mindconnect.agent.quarkus.security.DevUserInterceptor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.export.adapter.jsonrpc.McpExportJsonRpcAdapter;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;

/**
 * An MCP export over streamable HTTP: a client posts one message and reads the answer as JSON. There
 * is no stream to open and no session to end, so a GET or DELETE finds no route, which is how a
 * client learns that the server offers neither. A call is made by whom the host signs in and in the
 * namespace it binds, as a call to a screen is; the guards of the screens do not stand before it.
 */
@Singleton
public class McpExportRoute {

    private static final Logger log = LoggerFactory.getLogger(McpExportRoute.class);

    static final String PATH = "/api/mcp/:name";

    /** A message names a tool and its arguments; nothing larger is a message. */
    private static final long MAX_MESSAGE_SIZE = 4L * 1024 * 1024;

    private static final TypeReference<Map<String, Object>> MESSAGE = new TypeReference<>() { };

    private final McpExportJsonRpcAdapter adapter;
    private final ScopeSupplier scope;
    private final ObjectMapper mapper;
    private final DevUserInterceptor signIn;
    private final ScopeBindingInterceptor scopeBinding;

    McpExportRoute(McpExportJsonRpcAdapter adapter, ScopeSupplier scope, ObjectMapper mapper,
                   DevUserInterceptor signIn, ScopeBindingInterceptor scopeBinding) {
        this.adapter = adapter;
        this.scope = scope;
        this.mapper = mapper;
        this.signIn = signIn;
        this.scopeBinding = scopeBinding;
    }

    void mount(@Observes Router http) {
        http.post(PATH)
                .handler(BodyHandler.create(false).setBodyLimit(MAX_MESSAGE_SIZE))
                .blockingHandler(this::answerSignedInAndInScope, false);
    }

    private void answerSignedInAndInScope(RoutingContext context) {
        try {
            signIn.intercept(context, () -> scopeBinding.intercept(context, () -> answer(context)));
        } catch (Exception e) {
            log.error("POST {} failed", context.normalizedPath(), e);
            if (context.response().headWritten()) context.response().reset();
            else context.response().setStatusCode(500).end();
        }
    }

    private void answer(RoutingContext context) throws IOException {
        Optional<UserId> caller = scope.get().userIfAny();
        if (caller.isEmpty()) {
            context.response().setStatusCode(401).end();
            return;
        }
        Map<String, Object> message;
        try {
            message = mapper.readValue(context.body().asString(), MESSAGE);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            write(context, 400, Map.of("error", "An MCP message is one JSON object"));
            return;
        }
        try {
            Optional<Map<String, Object>> answer = adapter.answer(context.pathParam("name"), caller.get(), message);
            if (answer.isPresent()) write(context, 200, answer.get());
            else context.response().setStatusCode(202).end();
        } catch (UnknownMcpExportException e) {
            write(context, 404, Map.of("error", e.getMessage()));
        }
    }

    private void write(RoutingContext context, int status, Map<String, ?> body) throws IOException {
        context.response().setStatusCode(status).putHeader("Content-Type", "application/json")
                .end(mapper.writeValueAsString(body));
    }
}
