package ai.mindconnect.agent.api.rest.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * A refusal of the services answers exactly as the {@link ResponseStatusException} the services threw before they
 * left Spring: the same status, the same reason on the error page, the same body.
 */
class RequestRefusedAdviceTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Refusing())
            .setControllerAdvice(new RequestRefusedAdvice()).build();

    @Test
    void nobodySignedInAnswersAsThe401ItWas() throws Exception {
        assertSameAnswer("unauthenticated");
    }

    @Test
    void aSessionTheCallerMayNotSeeAnswersAsThe404ItWas() throws Exception {
        assertSameAnswer("not-found");
    }

    @Test
    void aSessionTheCallerMayNotChangeAnswersAsThe403ItWas() throws Exception {
        assertSameAnswer("forbidden");
    }

    @Test
    void theCallerOfASpringEndpointIsStillRequiredWithA401() {
        CurrentCaller nobody = new CurrentCaller(Optional::empty, true, "dev");

        assertThatThrownBy(() -> CurrentUserWebConfig.requireCaller(nobody))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.getReason()).isNull();
                });
    }

    private void assertSameAnswer(String kind) throws Exception {
        MockHttpServletResponse before = mvc.perform(get("/before/" + kind)).andReturn().getResponse();
        MockHttpServletResponse now = mvc.perform(get("/now/" + kind)).andReturn().getResponse();

        assertThat(now.getStatus()).isEqualTo(before.getStatus()).isNotEqualTo(200);
        assertThat(now.getErrorMessage()).isEqualTo(before.getErrorMessage());
        assertThat(now.getContentAsString()).isEqualTo(before.getContentAsString());
        assertThat(now.getHeaderNames()).isEqualTo(before.getHeaderNames());
    }

    /** What CurrentCaller and SessionAccess threw before ({@code /before}) and throw now ({@code /now}). */
    @RestController
    static class Refusing {

        @GetMapping("/before/{kind}")
        String before(@PathVariable String kind) {
            throw switch (kind) {
                case "unauthenticated" -> new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                case "not-found" -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such session");
                default -> new ResponseStatusException(HttpStatus.FORBIDDEN, "You may not write this session");
            };
        }

        @GetMapping("/now/{kind}")
        String now(@PathVariable String kind) {
            throw switch (kind) {
                case "unauthenticated" -> refusalOf(() -> new CurrentCaller(Optional::empty, true, "dev").require());
                case "not-found" -> refusalOf(() -> {
                    var sessions = new SessionFixture();
                    new SessionAccess(sessions.runtime(), new CallerAccess(sessions.runtime()))
                            .openOrRefuse(SessionId.random(), UserId.of("bob"), AccessAction.WRITE);
                });
                default -> new RequestRefusedException(RequestRefusedException.Reason.FORBIDDEN,
                        "You may not write this session");
            };
        }

        private static RequestRefusedException refusalOf(Runnable refused) {
            try {
                refused.run();
            } catch (RequestRefusedException e) {
                return e;
            }
            throw new AssertionError("not refused");
        }
    }
}
