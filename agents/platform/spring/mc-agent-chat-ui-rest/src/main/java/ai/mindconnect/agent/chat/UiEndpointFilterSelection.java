package ai.mindconnect.agent.chat;

import java.util.List;
import java.util.function.Function;

import org.springframework.beans.factory.ObjectProvider;

import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;

/**
 * UI endpoints in a Spring host: the {@link UiEndpointFilter} beans that pick a class, in their order, as the filters
 * the host hands {@code AdminUi.mountOn} and {@code ChatUi.mountOn} for the endpoints of that class — what the router
 * does for endpoints that are beans.
 */
public final class UiEndpointFilterSelection {

    private UiEndpointFilterSelection() {
    }

    public static Function<Class<?>, List<UiFilter>> filtersAround(ObjectProvider<UiEndpointFilter> endpointFilters) {
        List<UiEndpointFilter> filters = endpointFilters.orderedStream().toList();
        return type -> filters.stream().filter(filter -> filter.appliesTo(type)).map(UiEndpointFilter::filter).toList();
    }
}
