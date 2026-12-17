package ai.mindconnect.agent.tools.calendar;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tools.mail.OfficeTool;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.calendar.domain.CalendarEvent;
import ai.mindconnect.calendar.domain.EventDraft;
import ai.mindconnect.calendar.domain.EventTime;
import ai.mindconnect.calendar.domain.UserCalendar;
import ai.mindconnect.calendar.port.out.CalendarProvider;
import ai.mindconnect.calendar.port.out.CalendarStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** With a host that shows appointments, every appointment a tool names comes with the link that opens it there. */
class CalendarLinkToolsTest {

    private static final UserId ME = new UserId("me");
    private static final LocalDate DAY = LocalDate.of(2026, 9, 25);
    private static final CalendarEvent HOLIDAY = new CalendarEvent("e1", "main", "Holiday", EventTime.on(DAY, DAY),
            null, null, List.of(), null, false);
    private static final EventLink LINK = (account, calendar, day, id) -> "/calendar?account=" + account
            + "&calendar=" + calendar + "&date=" + day + "&event=" + id;

    @Test
    void every_listed_and_read_appointment_carries_its_link_and_the_list_says_how_to_use_it() {
        CalendarToolProvider provider = provider(LINK);
        String link = "  link: /calendar?account=memory.work&calendar=main&date=2026-09-25&event=e1\n";

        assertThat(answer(provider, CalendarTools.EVENTS, Map.of("from", "2026-09-25", "to", "2026-09-26")))
                .contains(link);
        assertThat(answer(provider, CalendarTools.READ, Map.of("calendar", "main", "id", "e1"))).contains(link);
        assertThat(tool(provider, CalendarTools.EVENTS).definition().description()).endsWith(OfficeTool.LINKED);
    }

    @Test
    void without_a_host_that_shows_appointments_there_is_no_link() {
        CalendarToolProvider provider = provider(null);

        assertThat(answer(provider, CalendarTools.EVENTS, Map.of("from", "2026-09-25", "to", "2026-09-26")))
                .contains("Holiday").doesNotContain("link:");
        assertThat(tool(provider, CalendarTools.EVENTS).definition().description()).doesNotContain("Markdown");
    }

    /** Bound as a host binds it: the accounts and the link, if any, found in the tool environment. */
    private static CalendarToolProvider provider(EventLink link) {
        MapToolEnvironment.Builder env = MapToolEnvironment.builder()
                .service(CalendarAccounts.class, new CalendarAccounts(connections(), List.of(new MemoryCalendar())));
        if (link != null) env.service(EventLink.class, link);
        CalendarToolProvider provider = new CalendarToolProvider();
        provider.bind(env.build());
        return provider;
    }

    private static Tool tool(CalendarToolProvider provider, String name) {
        return provider.create(new ToolRequest(ToolBinding.of(name), Optional.of(ToolCallScope.detached(ME)))).orElseThrow();
    }

    private static String answer(CalendarToolProvider provider, String name, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool(provider, name).execute(ToolCall.of("call", name, arguments))).text();
    }

    private static ConnectionResolver connections() {
        ToolConnection work = new ToolConnection() {
            @Override public String key() { return "work"; }
            @Override public String label() { return "Work"; }
            @Override public String provider() { return "memory"; }
            @Override public String value(String field) { return null; }
            @Override public boolean usable() { return true; }
        };
        return new ConnectionResolver() {
            @Override public List<ToolConnection> getConnections(UserId userId, String provider) {
                return provider.equals("memory") ? List.of(work) : List.of();
            }

            @Override public Optional<ToolConnection> resolve(UserId userId, String provider, String key) {
                return provider.equals("memory") && key.equals("work") ? Optional.of(work) : Optional.empty();
            }
        };
    }

    /** One calendar with one all-day appointment, read only. */
    private static final class MemoryCalendar implements CalendarStore, CalendarProvider {
        @Override public String provider() { return "memory"; }
        @Override public CalendarStore open(ToolConnection connection) { return this; }
        @Override public List<UserCalendar> calendars() { return List.of(new UserCalendar("main", "Main", null, true, true)); }
        @Override public List<CalendarEvent> events(String calendarId, Instant from, Instant to, int limit) { return List.of(HOLIDAY); }
        @Override public CalendarEvent read(String calendarId, String eventId) { return HOLIDAY; }
        @Override public boolean canCreate() { return false; }
        @Override public String create(EventDraft draft) { throw new UnsupportedOperationException(); }
        @Override public void update(String calendarId, String eventId, EventDraft draft) { throw new UnsupportedOperationException(); }
        @Override public void close() { }
    }
}
