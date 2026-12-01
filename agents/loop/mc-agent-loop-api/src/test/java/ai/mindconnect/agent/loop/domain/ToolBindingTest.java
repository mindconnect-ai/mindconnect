package ai.mindconnect.agent.loop.domain;

import java.util.List;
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

    @Test
    void a_binding_for_another_tool_names_that_tool_and_keeps_its_own_name() {
        ToolBinding contracts = ToolBinding.of("search_contracts").forTool("search_archive");

        assertThat(contracts.name()).isEqualTo("search_contracts");
        assertThat(contracts.tool()).contains("search_archive");
        assertThat(contracts.overrides()).isEqualTo(Map.of("tool", "search_archive"));
        assertThat(ToolBinding.of("glob").tool()).isEmpty();
        assertThat(ToolBinding.of("glob").withOverrides(Map.of("tool", " ")).tool()).isEmpty();
    }

    @Test
    void fixed_parameters_add_up_and_a_later_value_of_one_replaces_the_earlier() {
        ToolBinding fixed = ToolBinding.of("search_archive")
                .withFixedParameter("collection", "contracts")
                .withFixedParameters(Map.of("limit", 5))
                .withFixedParameter("collection", "invoices");

        assertThat(fixed.fixedParameters()).isEqualTo(Map.of("collection", "invoices", "limit", 5));
        assertThat(fixed.overrides()).isEqualTo(Map.of("fixedParameters", Map.of("collection", "invoices", "limit", 5)));
        assertThat(ToolBinding.of("glob").fixedParameters()).isEmpty();
    }

    @Test
    void required_parameters_add_up_once_each_in_the_order_named() {
        ToolBinding required = ToolBinding.of("web_read").withRequiredParameter("query", "site")
                .withRequiredParameter("query");

        assertThat(required.requiredParameters()).containsExactly("query", "site");
        assertThat(required.overrides()).isEqualTo(Map.of("requiredParameters", List.of("query", "site")));
        assertThat(ToolBinding.of("glob").requiredParameters()).isEmpty();
    }

    @Test
    void the_named_withers_keep_what_else_is_configured_and_write_a_result_limit() {
        ToolBinding configured = ToolBinding.of("search_contracts")
                .withOverrides(Map.of("baseDir", "docs"))
                .forTool("search_archive")
                .withFixedParameter("collection", "contracts")
                .withRequiredParameter("query")
                .withMaxResultChars(2000);

        assertThat(configured.overrides()).isEqualTo(Map.of("baseDir", "docs", "tool", "search_archive",
                "fixedParameters", Map.of("collection", "contracts"), "requiredParameters", List.of("query")));
        assertThat(configured.maxResultChars()).hasValue(2000);
    }

    @Test
    void the_readers_read_the_overrides_as_a_stored_agent_keeps_them() {
        ToolBinding stored = new ToolBinding("search_invoices", false, Map.of("overrides", Map.of(
                "tool", "search_archive", "fixedParameters", Map.of("collection", "invoices"),
                "requiredParameters", List.of("query", " ", "query"))));

        assertThat(stored.tool()).contains("search_archive");
        assertThat(stored.fixedParameters()).isEqualTo(Map.of("collection", "invoices"));
        assertThat(stored.requiredParameters()).containsExactly("query");
    }

    @Test
    void the_keys_before_0_9_are_still_read_and_written_over() {
        ToolBinding earlier = new ToolBinding("search_invoices", false, Map.of("overrides", Map.of(
                "tool", "search_archive", "params", Map.of("collection", "invoices"),
                "requiredParams", List.of("query", " ", "query"))));

        assertThat(earlier.fixedParameters()).isEqualTo(Map.of("collection", "invoices"));
        assertThat(earlier.requiredParameters()).containsExactly("query");
        assertThat(earlier.withFixedParameter("year", 2026).withRequiredParameter("year").overrides())
                .isEqualTo(Map.of("tool", "search_archive",
                        "fixedParameters", Map.of("collection", "invoices", "year", 2026),
                        "requiredParameters", List.of("query", "year")));
    }

    @Test
    void the_readers_take_a_stored_agent_apart() {
        ToolBinding stored = new ToolBinding("search_invoices", false, Map.of("overrides", Map.of(
                "tool", "search_archive", "fixedParameters", Map.of("collection", "invoices"),
                "requiredParameters", List.of("query", " ", "query"))));

        assertThat(stored.tool()).contains("search_archive");
        assertThat(stored.fixedParameters()).isEqualTo(Map.of("collection", "invoices"));
        assertThat(stored.requiredParameters()).containsExactly("query");
    }
}
