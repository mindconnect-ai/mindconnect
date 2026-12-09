package ai.mindconnect.taskqueue.jdbc;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.JdbcException;
import ai.mindconnect.taskqueue.TaskFailure;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskQueueException;

import com.fasterxml.jackson.core.type.TypeReference;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The task queue's jsonb columns on top of the shared {@link ai.mindconnect.jdbc.Json} codec;
 * it only adds the column types and reports failures as {@link TaskQueueException}.
 */
final class Json {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };
    private static final TypeReference<List<TaskNotification>> NOTIFICATIONS = new TypeReference<>() { };

    private final ai.mindconnect.jdbc.Json json;

    Json(JsonMapperFactory factory) {
        this.json = ai.mindconnect.jdbc.Json.of(factory);
    }

    String write(Object value) {
        // A payload that will not serialize is the "data only" rule being
        // broken; say so here rather than three hours later on another node.
        return translated(() -> json.write(value));
    }

    Map<String, Object> readMap(String value) {
        return value == null ? Map.of() : translated(() -> json.read(value, MAP));
    }

    Set<String> readStringSet(String value) {
        return value == null ? Set.of() : new LinkedHashSet<>(translated(() -> json.read(value, STRINGS)));
    }

    List<TaskNotification> readNotifications(String value) {
        return value == null ? List.of() : translated(() -> json.read(value, NOTIFICATIONS));
    }

    TaskFailure readFailure(String value) {
        return translated(() -> json.read(value, TaskFailure.class));
    }

    /** A stored JSONB value back as the plain Java value it came from. */
    Object readValue(String value) {
        return translated(() -> json.read(value, Object.class));
    }

    private static <T> T translated(Supplier<T> call) {
        try {
            return call.get();
        } catch (JdbcException e) {
            throw new TaskQueueException(e.getMessage(), e);
        }
    }
}
