package ai.mindconnect.agent.session.api.port.out;

import java.time.ZoneId;

import ai.mindconnect.agent.UserId;

/**
 * The time zone a user lives in, for what an agent is told of the date and the time. Without one,
 * everybody lives in the zone of the process: a program embedding the runtime has no users of its own.
 */
@FunctionalInterface
public interface UserTimeZone {

    ZoneId zoneOf(UserId user);
}
