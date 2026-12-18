package ai.mindconnect.agent.admin.ui.rest.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.servlet.DispatcherType;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.extension.adapter.memory.InMemoryExtensionActivationRepository;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.service.DefaultExtensionService;

/**
 * The route guard on a server's strict scope, which the namespace starter binds for every request and async
 * dispatch; only the error page's dispatch comes unbound. An extension's route it cannot rule on without a
 * namespace it refuses; every other path, bound or not, it leaves alone.
 */
class ExtensionRouteInterceptorTest {

    private static final ExtensionId SCHEDULER = ExtensionId.of("scheduler");
    private static final Scope ACME = Scope.of(new Namespace("acme"), UserId.of("david"));

    private final ThreadBoundScopeSupplier strict = ScopeSupplier.strict();
    private final InMemoryExtensionActivationRepository decisions = new InMemoryExtensionActivationRepository();
    // As the runtime's ExtensionService: the brand of the namespace at hand, asked of the scope per call.
    private final DefaultExtensionService extensions = new DefaultExtensionService(new ExtensionRegistry(List.of(
            new Extension(new ExtensionManifest(SCHEDULER, "Scheduler", "1.0", null, null, null, null, true, null,
                    new ExtensionManifest.Contributes(null, null, null, new ExtensionManifest.Ui(null, List.of(
                            new ExtensionManifest.Ui.Route("/admin/scheduler/**", List.of("ADMIN")),
                            new ExtensionManifest.Ui.Route("/api/scheduler/jobs/**", List.of("ADMIN", "USER"))), null),
                            null, null, null, null)), "scheduler.jar"))),
            decisions, BrandActivationRepository.none(), () -> {
                strict.namespace();
                return Optional.empty();
            }, strict::namespace, Set.of());
    private final ExtensionRouteInterceptor routes = new ExtensionRouteInterceptor(extensions);

    @Test
    void bound_an_extension_route_passes_while_on_and_answers_404_once_switched_off() throws Exception {
        assertThat(strict.callIn(ACME, () -> status("/admin/scheduler"))).isEqualTo(200);

        strict.runIn(ACME, () -> extensions.disable(SCHEDULER, UserId.of("david")));

        assertThat(strict.callIn(ACME, () -> status("/admin/scheduler"))).isEqualTo(404);
        assertThat(strict.callIn(ACME, () -> status("/api/scheduler/jobs"))).isEqualTo(404);
    }

    @Test
    void unbound_a_path_no_extension_owns_passes() throws Exception {
        assertThat(status("/admin/agents")).isEqualTo(200);
        assertThat(status("/css/admin.css")).isEqualTo(200);
    }

    @Test
    void the_error_dispatch_comes_unbound_and_passes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
        request.setDispatcherType(DispatcherType.ERROR);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(routes.preHandle(request, response, new Object())).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void unbound_an_extension_route_is_refused_not_let_through() throws Exception {
        assertThat(status("/admin/scheduler")).isEqualTo(404);
        assertThat(status("/api/scheduler/jobs/42")).isEqualTo(404);
    }

    private int status(String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean passed = routes.preHandle(request, response, new Object());
        assertThat(passed).isEqualTo(response.getStatus() == 200);
        return response.getStatus();
    }
}
