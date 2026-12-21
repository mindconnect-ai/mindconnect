package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiFilter;
import io.quarkus.arc.All;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.function.Function;

/** Picks, for an endpoint class, the {@link UiEndpointFilter} beans that stand around its endpoints. */
@Singleton
public class UiEndpointFilterSelection {

    private final List<UiEndpointFilter> filters;

    UiEndpointFilterSelection(@All List<UiEndpointFilter> filters) {
        this.filters = filters;
    }

    public Function<Class<?>, List<UiFilter>> filtersAround() {
        return type -> filters.stream().filter(filter -> filter.appliesTo(type)).map(UiEndpointFilter::filter).toList();
    }
}
