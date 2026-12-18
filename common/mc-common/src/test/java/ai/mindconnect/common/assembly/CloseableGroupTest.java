package ai.mindconnect.common.assembly;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CloseableGroupTest {

    @Test
    void the_members_close_last_made_first() {
        List<String> closed = new ArrayList<>();

        new CloseableGroup("test", List.of(() -> closed.add("first"), () -> closed.add("second"))).close();

        assertThat(closed).containsExactly("second", "first");
    }

    @Test
    void a_failing_member_does_not_keep_the_others_open_and_the_first_failure_is_thrown_with_the_rest() {
        List<String> closed = new ArrayList<>();
        AutoCloseable broken = () -> {
            throw new IllegalStateException("broken");
        };
        AutoCloseable alsoBroken = () -> {
            throw new IllegalStateException("also broken");
        };

        assertThatThrownBy(() -> new CloseableGroup("the loop", List.of(() -> closed.add("first"), broken,
                alsoBroken)).close())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Closing the loop failed")
                .hasRootCauseMessage("also broken")
                .satisfies(e -> assertThat(e.getSuppressed()).extracting(Throwable::getMessage)
                        .containsExactly("broken"));
        assertThat(closed).containsExactly("first");
    }
}
