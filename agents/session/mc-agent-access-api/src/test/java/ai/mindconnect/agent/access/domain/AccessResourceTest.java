package ai.mindconnect.agent.access.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** A definition named by the kind clients use for it, as the REST API and the admin UI pass it on. */
class AccessResourceTest {

    @Test
    void every_kind_of_definition_names_its_resource() {
        assertThat(AccessResource.ofKind("agents", "assistant")).isEqualTo(AccessResource.Agent.of("assistant"));
        assertThat(AccessResource.ofKind("tools", "web_search")).isEqualTo(AccessResource.Tool.of("web_search"));
        assertThat(AccessResource.ofKind("mcp-servers", "github")).isEqualTo(AccessResource.McpServer.of("github"));
        assertThat(AccessResource.ofKind("vector-stores", "docs")).isEqualTo(AccessResource.VectorStore.of("docs"));
        assertThat(AccessResource.ofKind("skills", "pdf")).isEqualTo(AccessResource.Skill.of("pdf"));
        assertThat(AccessResource.ofKind("llm-configs", "opus")).isEqualTo(AccessResource.LlmConfig.of("opus"));
        assertThat(AccessResource.ofKind("workflows", "payroll")).isEqualTo(AccessResource.Workflow.of("payroll"));
    }

    @Test
    void any_other_kind_is_refused() {
        assertThatThrownBy(() -> AccessResource.ofKind("sessions", "x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'sessions'");
    }
}
