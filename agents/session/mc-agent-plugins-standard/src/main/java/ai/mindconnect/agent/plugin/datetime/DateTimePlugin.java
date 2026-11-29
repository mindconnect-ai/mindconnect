package ai.mindconnect.agent.plugin.datetime;

import java.time.Clock;
import java.util.function.Supplier;
import ai.mindconnect.agent.session.api.port.out.UserTimeZone;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.port.out.PromptVariableProvider;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The date and time in every agent's instructions: the values a template may
 * refer to — {@code current_date}, {@code current_datetime}, {@code current_time},
 * {@code time_zone} — and a section that says what day it is for the user,
 * whether the template asks or not. The day is the user's: a {@link UserTimeZone}
 * says where they live, a {@link Clock} what time it is; the JVM's zone and the
 * system clock where nobody provides them.
 *
 * <p>The section is written to the day, not the minute: the instructions
 * are the front of every request, and a line that changed every minute
 * would miss the provider's prompt cache on nearly every call.
 */
public final class DateTimePlugin implements Plugin {

    /**
     * The tool that tells the time of day, by the name its module defines it under; matched by name,
     * since that module is not a dependency of this one.
     */
    static final String TIME_TOOL = "get_current_datetime";

    private static final DateTimeFormatter SPOKEN = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME_OF_DAY = DateTimeFormatter.ofPattern("HH:mm");

    private Supplier<Clock> clock;
    /** The zone a user lives in, never the server's; asked with {@code null} for a session nobody owns. */
    private Supplier<UserTimeZone> zones;


    @Override
    public String name() {
        return "date-time";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(Clock.class, Clock::systemUTC);
        registry.provideDefault(UserTimeZone.class, () -> user -> ZoneId.systemDefault());
        clock = registry.supplier(Clock.class);
        zones = registry.supplier(UserTimeZone.class);
        registry.contribute(PromptVariableProvider.class, this::variables);
        registry.after(SessionHook.INSTRUCTIONS, (context, instructions) ->
                instructions + dateAndTime(context.session(), context.agent()));
    }

    /** {@code current_date}, {@code current_datetime}, {@code current_time} and {@code time_zone}, in the user's zone. */
    private Map<String, Object> variables(AgentDefinition agent, Session session) {
        ZonedDateTime local = Instant.now(clock.get()).atZone(zones.get().zoneOf(session.userId()));
        return Map.of("current_date", local.toLocalDate().toString(),
                "current_datetime", local.toInstant().toString(),
                "current_time", TIME_OF_DAY.format(local),
                "time_zone", local.getZone().getId());
    }

    /** The time of day only where the agent can ask for it: a sentence about a tool it lacks would mislead it. */
    private String dateAndTime(Session session, AgentDefinition agent) {
        ZonedDateTime local = Instant.now(clock.get()).atZone(zones.get().zoneOf(session.userId()));
        String zone = local.getZone().getId();
        String offset = local.getOffset().getTotalSeconds() == 0 ? "+00:00" : local.getOffset().getId();
        return "\n\n## Date and time\nToday is " + SPOKEN.format(local) + " (" + zone + ", UTC" + offset + ")."
                + "\nA time without an offset is a time in " + zone + " — what the user says (\"tomorrow at "
                + "16:00\") and what you pass to a tool (2026-09-25T16:16 is 16:16 in " + zone + "); write "
                + "an offset only for a time that is somewhere else. Times the tools show are in " + zone + " too."
                + (agent.binding(TIME_TOOL).isPresent() ? " For the time of day, call " + TIME_TOOL + "." : "");
    }
}
