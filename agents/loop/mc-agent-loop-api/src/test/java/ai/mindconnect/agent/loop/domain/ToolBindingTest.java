package ai.mindconnect.agent.loop.domain;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The readers of a binding read the keys an agent's definition stores; the withers write only what is set. */
class ToolBindingTest {

    @Test
    void a_bare_binding_sets_nothing() {
        ToolBinding bare = ToolBinding.of("glob");

        assertThat(bare.description()).isEmpty();
        assertThat(bare.overrides()).isEmpty();
        assertThat(bare.maxResultChars()).isEmpty();
        assertThat(bare.needsApproval()).isFalse();
        assertThat(bare.metadata()).isEmpty();
    }

    @Test
    void the_readers_read_the_stored_keys() {
        ToolBinding stored = new ToolBinding("web_read", true, Map.of(
                "description", "Reads one page.",
                "overrides", Map.of("baseDir", "docs"),
                "maxResultChars", 4000,
                "needsApproval", true));

        assertThat(stored.description()).contains("Reads one page.");
        assertThat(stored.overrides()).containsEntry("baseDir", "docs");
        assertThat(stored.maxResultChars()).hasValue(4000);
        assertThat(stored.needsApproval()).isTrue();
        assertThat(stored.deferred()).isTrue();
    }

    @Test
    void the_withers_write_what_the_readers_read_and_nothing_for_what_is_not_set() {
        ToolBinding written = ToolBinding.of("web_read")
                .withDescription("Reads one page.")
                .withOverrides(Map.of("baseDir", "docs"))
                .withMetadata(ToolBinding.MAX_RESULT_CHARS, 4000)
                .withNeedsApproval(true);

        assertThat(written.metadata()).isEqualTo(Map.of(
                "description", "Reads one page.",
                "overrides", Map.of("baseDir", "docs"),
                "maxResultChars", 4000,
                "needsApproval", true));
        assertThat(written.withDescription(null).withNeedsApproval(false)
                .withMetadata(ToolBinding.MAX_RESULT_CHARS, null).metadata())
                .isEqualTo(Map.of("overrides", Map.of("baseDir", "docs")));
    }
}
