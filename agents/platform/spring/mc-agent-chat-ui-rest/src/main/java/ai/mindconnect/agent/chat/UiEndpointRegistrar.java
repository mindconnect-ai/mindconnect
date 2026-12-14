package ai.mindconnect.agent.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.util.ClassUtils;

import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;

/**
 * UI endpoints: binds @UiEndpoint objects that are no beans to the router as the router binds beans, by the
 * generated bindings in their order and inside the endpoint filters that pick their class, and refuses to start
 * with an object no binding takes.
 */
public final class UiEndpointRegistrar implements UiRouterCustomizer {

    private final List<Object> endpoints;
    private final ObjectProvider<UiEndpointFilter> endpointFilters;

    public UiEndpointRegistrar(List<Object> endpoints, ObjectProvider<UiEndpointFilter> endpointFilters) {
        this.endpoints = List.copyOf(endpoints);
        this.endpointFilters = endpointFilters;
    }

    @Override
    public void customize(UiRouter router) {
        List<UiEndpointFilter> filters = endpointFilters.orderedStream().toList();
        List<Object> unbound = new ArrayList<>(endpoints);
        for (UiEndpointBinding<?> binding : ServiceLoader.load(UiEndpointBinding.class, ClassUtils.getDefaultClassLoader())) {
            for (Object endpoint : endpoints) {
                if (binding.type().isInstance(endpoint)) {
                    bind(router, binding, endpoint, filters);
                    unbound.remove(endpoint);
                }
            }
        }
        if (!unbound.isEmpty()) {
            throw new IllegalStateException("No @UiEndpoint binding for " + unbound.stream()
                    .map(endpoint -> endpoint.getClass().getName()).toList());
        }
    }

    private static <T> void bind(UiRouter router, UiEndpointBinding<T> binding, Object endpoint,
                                 List<UiEndpointFilter> filters) {
        UiFilter[] around = filters.stream().filter(filter -> filter.appliesTo(binding.type()))
                .map(UiEndpointFilter::filter).toArray(UiFilter[]::new);
        router.add(binding.endpoints(binding.type().cast(endpoint)), around);
    }
}
