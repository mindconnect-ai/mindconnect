package ai.mindconnect.taskqueue.jdbc;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskQueueException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonTest {

    private final Json json = new Json(new JsonMapperFactory(List.of()));

    @Test
    void writes_dates_as_iso_text_and_reads_the_columns_back() {
        assertThat(json.write(Map.of("at", Instant.parse("2026-01-02T03:04:05Z"))))
                .isEqualTo("{\"at\":\"2026-01-02T03:04:05Z\"}");
        assertThat(json.readMap("{\"a\":1}")).containsEntry("a", 1);
        assertThat(json.readStringSet("[\"x\",\"y\"]")).containsExactly("x", "y");
        assertThat(json.readValue("42")).isEqualTo(42);
    }

    @Test
    void empty_columns_read_as_empty_values() {
        assertThat(json.write(null)).isNull();
        assertThat(json.readMap(null)).isEmpty();
        assertThat(json.readStringSet(null)).isEqualTo(Set.of());
        assertThat(json.readNotifications(null)).isEmpty();
        assertThat(json.readFailure(null)).isNull();
    }

    @Test
    void failures_are_task_queue_exceptions() {
        assertThatThrownBy(() -> json.write(new Object()))
                .isInstanceOf(TaskQueueException.class);
        assertThatThrownBy(() -> json.readMap("not json"))
                .isInstanceOf(TaskQueueException.class);
    }
}
