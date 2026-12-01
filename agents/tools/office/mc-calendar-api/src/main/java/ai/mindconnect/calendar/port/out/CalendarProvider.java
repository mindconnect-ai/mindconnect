package ai.mindconnect.calendar.port.out;


import ai.mindconnect.agent.tool.domain.ToolConnection;

/**
 * One kind of calendar account: CalDAV here, Microsoft Graph and Google
 * Calendar elsewhere.
 *
 * <p>Found by {@code ServiceLoader}, so a new kind is a module rather than a
 * branch in a switch.
 */
public interface CalendarProvider {

    /** The connection provider this opens — {@code caldav}, {@code microsoft}, {@code google}. */
    String provider();

    /** The calendars on that connection, opened for one request and closed by the caller. */
    CalendarStore open(ToolConnection connection);
}
