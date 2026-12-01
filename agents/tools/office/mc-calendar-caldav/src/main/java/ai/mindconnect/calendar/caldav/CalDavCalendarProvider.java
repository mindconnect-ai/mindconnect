package ai.mindconnect.calendar.caldav;

import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.calendar.port.out.CalendarProvider;
import ai.mindconnect.calendar.port.out.CalendarStore;

import java.time.ZoneId;

/**
 * CalDAV as a kind of calendar account — the one every self-hosted calendar
 * and most mail providers speak. Found by {@code ServiceLoader}.
 */
public class CalDavCalendarProvider implements CalendarProvider {

    private final CalDavClient dav = new CalDavClient();

    @Override
    public String provider() {
        return CalDavAccount.PROVIDER;
    }

    @Override
    public CalendarStore open(ToolConnection connection) {
        return open(connection, ZoneId.systemDefault());
    }

    @Override
    public CalendarStore open(ToolConnection connection, ZoneId zone) {
        return new CalDavCalendarStore(dav, CalDavAccount.from(connection), zone);
    }
}
