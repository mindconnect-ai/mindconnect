package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.chat.ui.route.StreamControllerRoutes;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import static org.assertj.core.api.Assertions.assertThat;

/** The hand-written route of the stream cancel names the verb and path the controller answers. */
class StreamControllerRoutesTest {

    @Test
    void the_cancel_route_is_the_controllers_mapping() throws Exception {
        String base = StreamController.class.getAnnotation(RequestMapping.class).value()[0];
        String path = StreamController.class.getMethod("cancel", String.class, UserId.class)
                .getAnnotation(DeleteMapping.class).value()[0];

        assertThat(StreamControllerRoutes.CANCEL.method()).isEqualTo("DELETE");
        assertThat(StreamControllerRoutes.CANCEL.path()).isEqualTo(base + path);
        assertThat(StreamControllerRoutes.cancel("msg-list-a b").getUrl()).isEqualTo("/chat/api/streams/msg-list-a%20b");
    }
}
