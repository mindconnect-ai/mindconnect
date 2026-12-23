package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.UiRouter;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A screen that refuses its caller answers 403 with the reason, whichever host serves it. */
class AdminUiRefusalTest {

    @Test
    void a_denied_access_is_answered_as_forbidden_with_its_reason() throws Exception {
        UiRouter router = AdminUi.answerRefusals(new UiRouter().handle(UiRoute.post("/denied"), request -> {
            throw new AccessDeniedException(null, AccessAction.USE, null);
        }));

        UiResponse response = router.dispatch(router.find("POST", "/denied").orElseThrow().build());

        assertThat(response).isInstanceOfSatisfying(UiResponse.Forbidden.class,
                forbidden -> assertThat(forbidden.message()).contains("may not use"));
    }
}
