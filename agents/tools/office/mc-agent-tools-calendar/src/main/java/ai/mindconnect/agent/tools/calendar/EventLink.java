package ai.mindconnect.agent.tools.calendar;

import java.time.LocalDate;

/**
 * Where the host shows one appointment: the link the calendar tools put
 * beside every appointment they list, so the agent can hand the person a link
 * that opens it.
 *
 * <p>A host with a calendar screen provides one in the {@code ToolEnvironment};
 * without one the tools list no links.
 */
@FunctionalInterface
public interface EventLink {

    /**
     * The link that opens the appointment over its day.
     *
     * @param account  the account as the tools name it, {@code provider.key}
     * @param calendar the calendar id the appointment is in
     * @param day      the day it starts on, in the user's zone
     * @param eventId  the appointment id the tools gave
     */
    String open(String account, String calendar, LocalDate day, String eventId);
}
