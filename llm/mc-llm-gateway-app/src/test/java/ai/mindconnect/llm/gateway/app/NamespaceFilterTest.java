package ai.mindconnect.llm.gateway.app;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NamespaceFilterTest {

    private final BoundTenantScope scope = new BoundTenantScope();
    private final NamespaceFilter filter = new NamespaceFilter(scope);

    @Test
    void a_namespaced_request_runs_in_the_namespace_of_its_path_and_leaves_the_thread_unbound() throws Exception {
        List<String> seen = new ArrayList<>();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/gateway/api/ns/alpha/configs/chat");
        request.setContextPath("/gateway");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.add(scope.tenant().namespace()));

        assertThat(seen).containsExactly("alpha");
        assertThatThrownBy(scope::tenant).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_request_outside_the_namespaced_paths_binds_no_namespace() throws Exception {
        List<Boolean> bound = new ArrayList<>();

        filter.doFilter(new MockHttpServletRequest("GET", "/v3/api-docs"), new MockHttpServletResponse(),
                (req, res) -> bound.add(isBound()));

        assertThat(bound).containsExactly(false);
    }

    @Test
    void a_nested_binding_restores_the_namespace_it_interrupted() throws Exception {
        String after = scope.callIn("outer", () -> {
            scope.runIn("inner", () -> assertThat(scope.tenant().namespace()).isEqualTo("inner"));
            return scope.tenant().namespace();
        });

        assertThat(after).isEqualTo("outer");
    }

    private boolean isBound() {
        try {
            scope.tenant().namespace();
            return true;
        } catch (IllegalStateException unbound) {
            return false;
        }
    }
}
