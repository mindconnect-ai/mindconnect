package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.route.ChatStreamRoutes;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** Endpoint objects that are no beans reach the router with the endpoint filters that pick their class, or the start fails. */
class UiEndpointRegistrarTest {

    @Test
    void an_endpoint_object_is_bound_inside_the_filters_that_pick_its_class_and_no_others() throws Exception {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("streams", UiEndpointFilter.of(ChatStreamUiService.class::equals,
                (request, next) -> UiResponse.text("filtered")));
        beans.addBean("turns", UiEndpointFilter.of(TurnUiService.class::equals,
                (request, next) -> UiResponse.text("wrong filter")));
        UiRouter router = new UiRouter();

        new UiEndpointRegistrar(List.of(new ChatStreamUiService(null, null, null)),
                beans.getBeanProvider(UiEndpointFilter.class)).customize(router);

        assertThat(router.routes()).contains(ChatStreamRoutes.LIST);
        assertThat(router.dispatch(UiRequest.of(ChatStreamRoutes.LIST).build()))
                .isEqualTo(UiResponse.text("filtered"));
    }

    @Test
    void an_object_no_binding_takes_stops_the_start() {
        UiEndpointRegistrar registrar = new UiEndpointRegistrar(List.of("no endpoint"),
                new StaticListableBeanFactory().getBeanProvider(UiEndpointFilter.class));

        assertThatIllegalStateException().isThrownBy(() -> registrar.customize(new UiRouter()))
                .withMessageContaining("java.lang.String");
    }
}
