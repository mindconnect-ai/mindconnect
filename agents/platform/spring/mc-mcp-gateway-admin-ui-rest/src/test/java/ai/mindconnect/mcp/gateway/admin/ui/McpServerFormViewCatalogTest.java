package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A catalog take-over fills each secret with its {@code ${NAME}} placeholder, which a registration may
 * not use yet; the form says to replace it before the operator meets the refusal at Test connection.
 */
class McpServerFormViewCatalogTest {

    private final McpTargetForm targetForm = new McpTargetForm(new JsonMapperFactory(List.of()));

    private String rendered(List<McpCatalogEntry.RequiredValue> required) throws Exception {
        McpCatalogEntry entry = new McpCatalogEntry("github-official", "GitHub Official", "Talks to GitHub", null, null,
                new McpTarget.Docker("mcp/github:latest", List.of(),
                        Map.of("GITHUB_PERSONAL_ACCESS_TOKEN", "${GITHUB_PERSONAL_ACCESS_TOKEN}"), List.of(), List.of()),
                List.of("get_issue"), required);
        return new ObjectMapper().writeValueAsString(new McpServerFormView(null, true, null, null, entry, targetForm).render());
    }

    @Test
    void a_take_over_with_secrets_says_to_replace_their_placeholders_with_the_values() throws Exception {
        assertThat(rendered(List.of(new McpCatalogEntry.RequiredValue("GITHUB_PERSONAL_ACCESS_TOKEN", "a token", true))))
                .contains("Needs GITHUB_PERSONAL_ACCESS_TOKEN")
                .contains("Replace each ${NAME} in the target with the value itself");
    }

    @Test
    void a_take_over_without_secrets_says_nothing_about_placeholders() throws Exception {
        assertThat(rendered(List.of())).doesNotContain("Replace each ${NAME}");
    }
}
