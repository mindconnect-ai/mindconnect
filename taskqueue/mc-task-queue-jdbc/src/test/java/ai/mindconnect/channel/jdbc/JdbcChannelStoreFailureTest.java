package ai.mindconnect.channel.jdbc;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskQueueException;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A database that does not answer fails a channel the way it fails the queue's other stores. */
class JdbcChannelStoreFailureTest {

    @Test
    void everyOperationFailsWithTheQueuesException() {
        var nowhere = new PGSimpleDataSource();
        // Port 1 on the loopback address: refused at once, nothing listens there.
        nowhere.setUrl("jdbc:postgresql://127.0.0.1:1/none?connectTimeout=1");
        var store = new JdbcChannelStore<>(nowhere, String.class, new JsonMapperFactory(List.of()));

        assertThatThrownBy(() -> store.append("c", "x")).isInstanceOf(TaskQueueException.class).hasCauseInstanceOf(Exception.class);
        assertThatThrownBy(() -> store.readAfter("c", 0, 10)).isInstanceOf(TaskQueueException.class);
        assertThatThrownBy(() -> store.purgeBefore("c", 1)).isInstanceOf(TaskQueueException.class);
        assertThatThrownBy(() -> store.purgeOlderThan("c", Instant.now())).isInstanceOf(TaskQueueException.class);
        assertThatThrownBy(() -> store.lastSeq("c")).isInstanceOf(TaskQueueException.class);
    }
}
