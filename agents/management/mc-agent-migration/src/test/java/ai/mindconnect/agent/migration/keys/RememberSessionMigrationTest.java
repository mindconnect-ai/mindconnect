package ai.mindconnect.agent.migration.keys;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

class RememberSessionMigrationTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void a_remembered_approval_says_session_and_a_second_run_finds_nothing() throws Exception {
        ObjectNode message = (ObjectNode) json.readTree("""
                {"id": "m-1", "type": "INTERRUPTION",
                 "metadata": {"answer": {"approved": true, "remember": true}, "answerId": "a-1"}}""");

        assertThat(RememberSessionMigration.message(message)).isTrue();

        assertThat(message).isEqualTo(json.readTree("""
                {"id": "m-1", "type": "INTERRUPTION",
                 "metadata": {"answer": {"approved": true, "remember": "session"}, "answerId": "a-1"}}"""));
        assertThat(RememberSessionMigration.message(message)).as("nothing left to do").isFalse();
    }

    @Test
    void remember_false_goes_and_a_message_without_an_answer_is_left() throws Exception {
        ObjectNode once = (ObjectNode) json.readTree("""
                {"metadata": {"answer": {"approved": true, "remember": false}}}""");
        ObjectNode plain = (ObjectNode) json.readTree("""
                {"metadata": {"remember": true}}""");

        assertThat(RememberSessionMigration.message(once)).isTrue();
        assertThat(once).isEqualTo(json.readTree("""
                {"metadata": {"answer": {"approved": true}}}"""));
        assertThat(RememberSessionMigration.message(plain)).isFalse();
        assertThat(new RememberSessionMigration(StoredDocuments.none()).migrate()).endsWith("in 0 message(s)");
    }
}
