package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.api.service.SessionFixture;

/**
 * A running turn over REST: what a message said into it became is the caller's to read, what waits
 * is listed and taken back, a session not there a 404 before anything reaches the turns.
 */
class RunningTurnApiControllerTest {

    private final TestCallers callers = new TestCallers();
    private final SessionFixture sessions = new SessionFixture();
    private final TurnService turnService = mock(TurnService.class);
    private MockMvc mvc;
    private SessionId alices;

    @BeforeEach
    void setUp() {
        when(sessions.runtime().turnService()).thenReturn(turnService);
        RunningTurnApiController controller = new RunningTurnApiController(sessions.runtime());
        mvc = MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver())
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice()).build();
        alices = sessions.openOn("a1", "alice").id();
        callers.actAs("alice");
    }

    @Test
    void a_steered_message_answers_what_became_of_it_and_falls_back_to_nothing() throws Exception {
        when(turnService.steer(alices, "Use the other file.")).thenReturn(java.util.Optional.of(TurnId.of("t1")),
                java.util.Optional.empty());

        mvc.perform(post("/api/sessions/" + alices.value() + "/steer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Use the other file.\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/sessions/" + alices.value() + "/steer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Use the other file.\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("turn_not_running"));
        org.mockito.Mockito.verify(turnService, org.mockito.Mockito.never()).submit(any(), any());
    }

    @Test
    void steering_takes_chats_body_in_text_alone() throws Exception {
        String steer = "/api/sessions/" + alices.value() + "/steer";

        mvc.perform(post(steer).contentType(MediaType.TEXT_PLAIN).content("Use the other file."))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(post(steer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Look.\",\"parts\":[{\"kind\":\"image\",\"fileId\":\"file-1\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(post(steer).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\" \"}"))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verify(turnService, org.mockito.Mockito.never()).steer(any(SessionId.class), any(String.class));
    }

    @Test
    void what_waits_is_listed_oldest_first_and_taken_back_by_its_id() throws Exception {
        when(turnService.getWaitingMessages(alices)).thenReturn(List.of(
                new WaitingMessage("m1", WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                        List.of(new ContentPart.Text("Shorter, please.")), Instant.parse("2026-12-06T10:00:00Z")),
                new WaitingMessage("t2", WaitingMessage.Kind.FOLLOW_UP, TurnId.of("t2"),
                        List.of(new ContentPart.Text("Then mail it.")), Instant.parse("2026-12-06T10:00:01Z"))));
        when(turnService.withdrawMessage(alices, "m1")).thenReturn(true);

        mvc.perform(get("/api/sessions/" + alices.value() + "/waiting-messages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].kind").value("steering"))
                .andExpect(jsonPath("$.data[0].content[0].kind").value("text"))
                .andExpect(jsonPath("$.data[0].content[0].text").value("Shorter, please."))
                .andExpect(jsonPath("$.data[1].kind").value("follow_up"))
                .andExpect(jsonPath("$.data[1].turnId").value("t2"));
        mvc.perform(delete("/api/sessions/" + alices.value() + "/waiting-messages/m1"))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/sessions/" + alices.value() + "/waiting-messages/gone"))
                .andExpect(status().isNotFound());
    }

    @Test
    void a_session_that_is_not_there_is_not_found_and_reaches_no_turn() throws Exception {
        String missing = SessionId.random().value();

        mvc.perform(post("/api/sessions/" + missing + "/steer").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hi\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/" + missing + "/waiting-messages")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/" + missing + "/waiting-messages/m1")).andExpect(status().isNotFound());

        verifyNoInteractions(turnService);
    }
}
