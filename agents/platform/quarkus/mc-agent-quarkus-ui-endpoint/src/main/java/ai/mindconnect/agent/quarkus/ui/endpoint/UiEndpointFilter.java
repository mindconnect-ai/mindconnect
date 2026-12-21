package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiFilter;

import java.util.function.Predicate;

/**
 * A filter around the endpoints of some classes only, as a bean: whoever mounts endpoint objects
 * asks {@link UiEndpointFilterSelection} which of these stand around a class.
 */
public record UiEndpointFilter(Predicate<Class<?>> applies, UiFilter filter) {

    public boolean appliesTo(Class<?> endpointType) {
        return applies.test(endpointType);
    }
}
