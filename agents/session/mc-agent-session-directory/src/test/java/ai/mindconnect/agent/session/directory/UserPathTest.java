package ai.mindconnect.agent.session.directory;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** A path configured for every user: {@code ~} for the account's home, a user id as one segment. */
class UserPathTest {

    @Test
    void aUserIdBecomesOnePathSegment() {
        String digest = "\\+[0-9a-f]{10}";
        assertThat(UserPath.pathSafe("../etc")).as("no dot-dot, no separator").matches("_\\._etc" + digest);
        assertThat(UserPath.pathSafe("a/b")).matches("a_b" + digest);
        assertThat(UserPath.pathSafe(".hidden")).matches("_hidden" + digest);
        assertThat(UserPath.pathSafe("alice@example.com")).matches("alice_example\\.com" + digest);
        assertThat(UserPath.pathSafe("..")).matches("_\\." + digest);
        assertThat(UserPath.pathSafe("alice@example.com")).as("the same id, the same segment")
                .isEqualTo(UserPath.pathSafe("alice@example.com"));
    }

    @Test
    void aSafeIdKeepsItsSegment_soAnExistingHomeStaysWhereItIs() {
        for (String id : java.util.List.of("alice", "olivia", "mc_user", "alice_example.com", "_bob",
                "user-1", "a.b")) {
            assertThat(UserPath.pathSafe(id)).isEqualTo(id);
        }
    }

    @Test
    void twoIdsNeverShareASegment() {
        assertThat(UserPath.pathSafe("alice@example.com"))
                .isNotEqualTo(UserPath.pathSafe("alice_example.com"));
        assertThat(UserPath.pathSafe(".bob")).isNotEqualTo(UserPath.pathSafe("_bob"));
        assertThat(UserPath.pathSafe("a/b")).isNotEqualTo(UserPath.pathSafe("a:b"));
    }

    @Test
    void tildeStandsForHome() {
        String home = System.getProperty("user.home");
        assertThat(UserPath.expand("~")).isEqualTo(Path.of(home));
        assertThat(UserPath.expand("~/src")).isEqualTo(Path.of(home, "src"));
        assertThat(UserPath.expand("$HOME/src")).isEqualTo(Path.of(home, "src"));
        assertThat(UserPath.expand("/opt/x")).isEqualTo(Path.of("/opt/x"));
    }

    @Test
    void aPathIsShownAsItsOwnerKnowsIt_neverAsAPathOfTheServer() {
        String home = System.getProperty("user.home");
        assertThat(UserPath.shown(Path.of(home, ".mindconnect", "agents"))).isEqualTo("~/.mindconnect/agents");
        assertThat(UserPath.shown(Path.of(home))).isEqualTo("~");
        assertThat(UserPath.shown(Path.of("/srv/mindconnect/users/ada/agents"))).isEqualTo("…/agents");
    }
}
