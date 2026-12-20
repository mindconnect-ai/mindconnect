package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.route.ChatStreamRoutes;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.ui.shared.UiEndpointObjectBinder;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** Endpoint objects reach the router inside the filters chosen for their class, or the start fails. */
class UiEndpointObjectBinderTest {

    @Test
    void an_endpoint_object_is_bound_inside_the_filters_chosen_for_its_class() throws Exception {
        UiRouter router = new UiRouter();

        UiEndpointObjectBinder.bind(router, List.of(new ChatStreamUiService(null, null, null)),
                type -> type == ChatStreamUiService.class ? List.of((request, next) -> UiResponse.text("filtered"))
                        : List.of((request, next) -> UiResponse.text("wrong filter")));

        assertThat(router.routes()).contains(ChatStreamRoutes.LIST);
        assertThat(router.dispatch(UiRequest.of(ChatStreamRoutes.LIST).build())).isEqualTo(UiResponse.text("filtered"));
    }

    @Test
    void an_object_no_binding_takes_stops_the_start() {
        assertThatIllegalStateException()
                .isThrownBy(() -> UiEndpointObjectBinder.bind(new UiRouter(), List.of("no endpoint"), type -> List.of()))
                .withMessageContaining("java.lang.String");
    }
}
