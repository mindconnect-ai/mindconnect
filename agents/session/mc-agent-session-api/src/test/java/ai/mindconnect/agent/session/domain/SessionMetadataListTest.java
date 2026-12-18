package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;

class SessionMetadataListTest {

    private static final SessionMetadataList APPROVED = new SessionMetadataList("approvedTools");

    private static Session keeping(Object stored) {
        Map<String, Object> metadata = new HashMap<>();
        if (stored != null) {
            metadata.put("approvedTools", stored);
        }
        return new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null, metadata, Instant.EPOCH);
    }

    @Test
    void aStoredListIsReadAsItsNames() {
        assertThat(APPROVED.names(keeping(List.of("bash", "web_search")))).containsExactly("bash", "web_search");
    }

    @Test
    void nothingOrSomethingOtherThanAListIsReadAsNoNames() {
        assertThat(APPROVED.names(keeping(null))).isEmpty();
        assertThat(APPROVED.names(keeping("bash"))).isEmpty();
        assertThat(APPROVED.names(keeping(Map.of("bash", true)))).isEmpty();
    }

    @Test
    void anEntryThatIsNoTextIsReadAsItsText() {
        assertThat(APPROVED.names(keeping(List.of("bash", 7)))).containsExactly("bash", "7");
    }

    @Test
    void addingKeepsTheStoredFormAPlainListOfStrings_andNoNameTwice() {
        Session added = APPROVED.withAdded(keeping(List.of("bash")), List.of("web_search", "bash"));

        assertThat(added.metadata().get("approvedTools")).isEqualTo(List.of("bash", "web_search"));
        assertThat(APPROVED.withAdded(keeping("broken"), List.of("bash")).metadata().get("approvedTools"))
                .isEqualTo(List.of("bash"));
    }

    @Test
    void withReplacesTheNames() {
        assertThat(APPROVED.with(keeping(List.of("bash")), List.of("web_search")).metadata().get("approvedTools"))
                .isEqualTo(List.of("web_search"));
    }
}
