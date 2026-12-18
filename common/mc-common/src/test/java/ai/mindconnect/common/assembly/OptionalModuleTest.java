package ai.mindconnect.common.assembly;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OptionalModuleTest {

    @Test
    void a_module_whose_class_is_there_is_present_and_required_without_complaint() {
        OptionalModule module = OptionalModule.ours("mc-common", CloseableGroup.class.getName());

        assertThat(module.isPresent()).isTrue();
        module.require("test()");
    }

    @Test
    void a_missing_module_fails_the_call_that_needs_it_with_the_artifact_to_add() {
        OptionalModule module = new OptionalModule("org.example:missing", "org.example.missing.Nothing");

        assertThat(module.isPresent()).isFalse();
        assertThatThrownBy(() -> module.require("mcpServer(...)"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("mcpServer(...) needs the module org.example:missing on the class path; "
                        + "add it as a dependency");
    }
}
