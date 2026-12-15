package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;

/** The endpoint filter beans that pick a class, and no others, are the filters around that class's endpoints. */
class UiEndpointFilterSelectionTest {

    @Test
    void a_class_gets_the_filters_that_pick_it_and_no_others() throws Exception {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("streams", UiEndpointFilter.of(ChatStreamUiService.class::equals,
                (request, next) -> UiResponse.text("filtered")));
        beans.addBean("turns", UiEndpointFilter.of(TurnUiService.class::equals,
                (request, next) -> UiResponse.text("wrong filter")));

        var filtersAround = UiEndpointFilterSelection.filtersAround(beans.getBeanProvider(UiEndpointFilter.class));

        assertThat(filtersAround.apply(ChatStreamUiService.class)).singleElement()
                .satisfies(filter -> assertThat(filter.filter(UiRequest.of(UiRoute.get("/x")).build(), request -> null))
                        .isEqualTo(UiResponse.text("filtered")));
        assertThat(filtersAround.apply(String.class)).isEmpty();
    }
}
