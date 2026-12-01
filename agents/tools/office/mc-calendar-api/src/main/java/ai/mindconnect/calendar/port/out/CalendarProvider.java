package ai.mindconnect.calendar.port.out;


import ai.mindconnect.agent.tool.domain.ToolConnection;

import java.time.ZoneId;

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

    /**
     * As {@link #open(ToolConnection)}, for a reader in {@code zone}: where the calendar keeps a
     * time without a zone, as iCalendar may, it is that reader's local time. A provider whose
     * times always carry their zone need not override this.
     */
    default CalendarStore open(ToolConnection connection, ZoneId zone) {
        return open(connection);
    }
}
