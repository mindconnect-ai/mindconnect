package ai.mindconnect.agent.api.rest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * The JSON the REST API answers with, written by a mapper made as the host makes it ({@link HostJson}).
 * Pins the shapes clients read.
 */
class ApiJsonTest {

    private static final ObjectMapper JSON = HostJson.MAPPER;

    static JsonNode written(Object value) throws Exception {
        return JSON.readTree(JSON.writeValueAsString(value));
    }

    static JsonNode json(String text) throws Exception {
        return JSON.readTree(text.replace('\'', '"'));
    }

    @Test
    void a_message_of_the_history_is_written_as_it_always_was() throws Exception {
        TurnMessage said = new TurnMessage("m1", TurnId.of("t1"), TurnMessage.Type.USER,
                List.of(new ContentPart.Text("Hi"), new ContentPart.Document(
                        new ContentPart.MediaSource.FileId("f1"), "plan.pdf")), List.of(), Map.of());

        assertThat(written(new ManagedMessage("m1", 3, Instant.parse("2026-01-01T10:00:00Z"), said,
                OptionalLong.of(1200), OptionalInt.empty()))).isEqualTo(json("""
                {'id':'m1','sequence':3,'sentAt':'2026-01-01T10:00:00Z',
                 'message':{'id':'m1','turnId':'t1','type':'USER',
                   'content':[{'kind':'text','text':'Hi'},
                              {'kind':'document','source':{'kind':'file','fileId':'f1'},'name':'plan.pdf'}],
                   'toolCalls':[],'metadata':{}},
                 'durationMillis':1200,'tokens':null}"""));
    }

    @Test
    void the_working_memory_shows_its_summary_and_each_message_with_what_is_sent() throws Exception {
        WorkingMemory memory = new WorkingMemory("Be brief.", 3, Optional.of("Earlier: a greeting."),
                List.of(new WorkingMemory.Entry(TurnMessage.user("Hi").stored("m1"), true, "[greeted]", 2)), 5,
                OptionalInt.of(200000));

        assertThat(written(memory)).isEqualTo(json("""
                {'instructions':'Be brief.','instructionTokens':3,'summary':'Earlier: a greeting.',
                 'messages':[{'message':{'id':'m1','turnId':null,'type':'USER',
                   'content':[{'kind':'text','text':'Hi'}],'toolCalls':[],'metadata':{}},
                   'sent':true,'sentAs':'[greeted]','tokens':2}],
                 'totalTokens':5,'contextWindowTokens':200000}"""));
    }

    @Test
    void a_waiting_message_an_open_question_and_an_answer_not_delivered() throws Exception {
        assertThat(written(new WaitingMessage("w1", WaitingMessage.Kind.STEERING, TurnId.of("t1"),
                List.of(new ContentPart.Text("Shorter.")), Instant.parse("2026-01-01T10:00:00Z"))))
                .isEqualTo(json("""
                        {'id':'w1','kind':'STEERING','turnId':'t1','content':[{'kind':'text','text':'Shorter.'}],
                         'createdAt':'2026-01-01T10:00:00Z'}"""));
        assertThat(written(new Interruption(TurnId.of("t1"), SessionId.of("s1"), Interruption.USER_INPUT,
                ToolCall.of("q1", "ask_user", Map.of("question", "Which city?")),
                Map.of(Interruption.QUESTION, "Which city?"), "m4", Instant.parse("2026-01-01T10:00:01Z"))))
                .isEqualTo(json("""
                        {'turnId':'t1','sessionId':'s1','kind':'user_input',
                         'call':{'callId':'q1','toolName':'ask_user','arguments':{'question':'Which city?'},
                                 'tool':'ask_user'},
                         'details':{'question':'Which city?'},'messageId':'m4',
                         'requestedAt':'2026-01-01T10:00:01Z'}"""));
        InterruptionAnswer late = InterruptionAnswer.of("q1", Map.of("text", "Paris"));
        assertThat(written(new AnswerDelivery(List.of(), List.of(new AnswerDelivery.NotDelivered(late,
                AnswerDelivery.NotDelivered.Reason.NOT_WAITING))))).isEqualTo(json("""
                {'turns':[],'notDelivered':[{'answer':{'interruptionId':'q1','answer':{'text':'Paris'}},
                                             'reason':'NOT_WAITING'}]}"""));
    }

    @Test
    void a_path_is_the_plain_path() throws Exception {
        assertThat(JSON.writeValueAsString(Map.of("dir", Path.of("/srv/work")))).isEqualTo("{\"dir\":\"/srv/work\"}");
    }
}
