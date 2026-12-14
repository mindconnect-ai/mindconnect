package ai.mindconnect.credentials.service;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.user.port.in.NotificationService;

/**
 * What a {@link DefaultConnectionService} asks beyond its store, each looked up at the call: the tool registry
 * for what to connect and how to test it, the renewal of a signed-in connection before a test, and the
 * notices for what a user still has to connect. {@link #NONE} knows no tools and raises nothing.
 */
public record ConnectionTools(Supplier<Optional<ToolRegistry>> toolRegistry, UnaryOperator<Connection> renew,
                              Supplier<Optional<NotificationService>> notificationService) {

    public static final ConnectionTools NONE = new ConnectionTools(Optional::empty, connection -> connection,
            Optional::empty);

    public ConnectionTools {
        Objects.requireNonNull(toolRegistry, "toolRegistry");
        Objects.requireNonNull(renew, "renew");
        Objects.requireNonNull(notificationService, "notificationService");
    }
}
