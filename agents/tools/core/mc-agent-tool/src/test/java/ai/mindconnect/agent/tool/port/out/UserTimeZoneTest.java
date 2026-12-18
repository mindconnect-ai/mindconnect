package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** A tool asks the environment for the user's zone, and gets the JVM's when the host has no resolver. */
class UserTimeZoneTest {

    @Test
    void aHostWithoutAResolverGetsTheJvmsZone() {
        UserTimeZone zones = UserTimeZone.of(MapToolEnvironment.builder().build());

        assertThat(zones.zoneOf(UserId.of("alice"))).isEqualTo(ZoneId.systemDefault());
        assertThat(UserTimeZone.of(null).zoneOf(null)).isEqualTo(ZoneId.systemDefault());
    }

    @Test
    void theHostsResolverIsTheOneTheToolsGet() {
        UserTimeZone perUser = user -> user != null && user.value().equals("alice")
                ? ZoneId.of("Europe/Zurich") : ZoneId.of("America/New_York");
        ToolEnvironment env = MapToolEnvironment.builder().service(UserTimeZone.class, perUser).build();

        assertThat(UserTimeZone.of(env).zoneOf(UserId.of("alice"))).isEqualTo(ZoneId.of("Europe/Zurich"));
        assertThat(UserTimeZone.of(env).zoneOf(UserId.of("bob"))).isEqualTo(ZoneId.of("America/New_York"));
        assertThat(UserTimeZone.fixed(ZoneId.of("Asia/Tokyo")).zoneOf(UserId.of("anyone")))
                .isEqualTo(ZoneId.of("Asia/Tokyo"));
    }

    @Test
    void parseTakesZoneIdsAndNothingElse() {
        assertThat(UserTimeZone.parse("Europe/Zurich")).contains(ZoneId.of("Europe/Zurich"));
        assertThat(UserTimeZone.parse(" UTC ")).contains(ZoneId.of("UTC"));
        assertThat(UserTimeZone.parse("Mars/Olympus_Mons")).isEmpty();
        assertThat(UserTimeZone.parse("")).isEmpty();
        assertThat(UserTimeZone.parse(null)).isEmpty();
        assertThat(UserTimeZone.parse("../../etc/passwd")).isEmpty();
    }
}
