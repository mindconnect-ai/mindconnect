package ai.mindconnect.agent.host.namespace;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Which paths are a program's calls, and which answer even to somebody in no namespace. */
class RequestScopeResolverTest {

    @Test
    void the_rest_api_and_the_responses_api_are_a_programs_calls() {
        assertThat(RequestScopeResolver.isApi("/api/sessions")).isTrue();
        assertThat(RequestScopeResolver.isApi("/v1/responses")).isTrue();
        assertThat(RequestScopeResolver.isApi("/admin/agents")).isFalse();
        assertThat(RequestScopeResolver.isApi("/apiary")).isFalse();
    }

    @Test
    void the_way_out_and_the_shell_assets_work_without_a_namespace() {
        assertThat(RequestScopeResolver.worksWithoutANamespace("/no-access")).isTrue();
        assertThat(RequestScopeResolver.worksWithoutANamespace("/no-access/personal")).isTrue();
        assertThat(RequestScopeResolver.worksWithoutANamespace("/sui/sui.css")).isTrue();
        assertThat(RequestScopeResolver.worksWithoutANamespace("/admin/agents")).isFalse();
        assertThat(RequestScopeResolver.worksWithoutANamespace("/login-as")).isFalse();
    }
}
