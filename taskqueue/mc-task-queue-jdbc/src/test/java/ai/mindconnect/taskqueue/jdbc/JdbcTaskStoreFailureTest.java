package ai.mindconnect.taskqueue.jdbc;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskQueueException;

/** A database that does not answer fails the task store with the queue's exception and what the database said beneath it. */
class JdbcTaskStoreFailureTest {

    @Test
    void a_failed_operation_keeps_the_database_failure_as_its_cause() {
        var nowhere = new PGSimpleDataSource();
        // Port 1 on the loopback address: refused at once, nothing listens there.
        nowhere.setUrl("jdbc:postgresql://127.0.0.1:1/none?connectTimeout=1");
        var store = new JdbcTaskStore(nowhere, "node", Duration.ofSeconds(30), new JsonMapperFactory(List.of()));

        assertThatThrownBy(() -> store.find("t")).isInstanceOf(TaskQueueException.class)
                .hasCauseInstanceOf(SQLException.class);
        assertThatThrownBy(() -> store.claimNext(Set.of("any"))).isInstanceOf(TaskQueueException.class)
                .hasCauseInstanceOf(SQLException.class);
    }
}
