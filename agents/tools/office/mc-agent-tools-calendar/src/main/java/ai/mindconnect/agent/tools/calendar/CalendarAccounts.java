package ai.mindconnect.agent.tools.calendar;

import ai.mindconnect.calendar.domain.CalendarStoreException;
import ai.mindconnect.calendar.domain.ConnectedCalendar;
import ai.mindconnect.calendar.port.out.CalendarProvider;
import ai.mindconnect.calendar.port.out.CalendarStore;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.agent.tool.port.out.AccountRegistry;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;

import java.time.ZoneId;
import java.util.List;
import java.util.ServiceLoader;

/**
 * The calendar accounts one user has attached, and how to open one.
 *
 * <p>Which kinds exist is not decided here: every {@link CalendarProvider} on
 * the classpath brings one. With the CalDAV module alone that is any CalDAV
 * server — a mail provider's calendar, a Nextcloud, a Radicale; with the
 * hosted modules beside it, Outlook and Google Calendar appear under the same
 * ids and the same tools.
 *
 * <p>An account is named {@code provider.key} — {@code caldav.web},
 * {@code microsoft.work} — as the screens and the tools name it.
 */
public class CalendarAccounts extends AccountRegistry<CalendarProvider, CalendarStore, ConnectedCalendar> {

    /** Every provider the classpath brings. */
    public CalendarAccounts(ConnectionResolver connectionResolver) {
        this(connectionResolver, ServiceLoader.load(CalendarProvider.class).stream().map(ServiceLoader.Provider::get).toList());
    }

    /** The providers given — for a host that builds them itself, and for tests. */
    public CalendarAccounts(ConnectionResolver connectionResolver, List<CalendarProvider> providers) {
        super(connectionResolver, providers, "calendar");
    }

    @Override
    protected String providerName(CalendarProvider provider) {
        return provider.provider();
    }

    @Override
    protected ConnectedCalendar account(String provider, ToolConnection connection) {
        return new ConnectedCalendar(provider, connection.key(), connection.label(), connection.usable());
    }

    @Override
    protected String idOf(ConnectedCalendar account) {
        return account.id();
    }

    @Override
    protected CalendarStore open(CalendarProvider provider, ToolConnection connection) {
        return provider.open(connection);
    }

    /** As {@link #open(UserId, String)}, for a reader in {@code zone} ({@link CalendarProvider#open(ToolConnection, ZoneId)}). */
    public CalendarStore open(UserId user, String accountId, ZoneId zone) {
        return opened(user, accountId, (provider, connection) -> provider.open(connection, zone));
    }

    @Override
    protected RuntimeException refused(String message) {
        return new CalendarStoreException(message);
    }
}
