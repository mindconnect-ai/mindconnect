package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiRouter;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Function;

/** UI endpoints: binds @UiEndpoint objects to a router by their generated bindings, each inside the filters chosen for its class, and refuses an object no binding takes. */
public final class UiEndpointObjectBinder {

    private UiEndpointObjectBinder() {
    }

    public static void bind(UiRouter router, List<Object> endpoints, Function<Class<?>, List<UiFilter>> filtersAroundEndpointsOf) {
        List<Object> unboundEndpoints = new ArrayList<>(endpoints);
        for (UiEndpointBinding<?> binding : ServiceLoader.load(UiEndpointBinding.class, classLoader())) {
            for (Object endpoint : endpoints) {
                if (binding.type().isInstance(endpoint)) {
                    bindOne(router, binding, endpoint, filtersAroundEndpointsOf.apply(binding.type()));
                    unboundEndpoints.remove(endpoint);
                }
            }
        }
        if (!unboundEndpoints.isEmpty()) {
            throw new IllegalStateException("No @UiEndpoint binding for " + unboundEndpoints.stream()
                    .map(endpoint -> endpoint.getClass().getName()).toList());
        }
    }

    private static <T> void bindOne(UiRouter router, UiEndpointBinding<T> binding, Object endpoint, List<UiFilter> filters) {
        router.add(binding.endpoints(binding.type().cast(endpoint)), filters.toArray(UiFilter[]::new));
    }

    private static ClassLoader classLoader() {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        return contextClassLoader != null ? contextClassLoader : UiEndpointObjectBinder.class.getClassLoader();
    }
}
