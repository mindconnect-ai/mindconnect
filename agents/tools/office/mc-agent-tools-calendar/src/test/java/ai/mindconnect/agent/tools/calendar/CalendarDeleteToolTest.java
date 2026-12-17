package ai.mindconnect.agent.tools.calendar;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.calendar.domain.CalendarEvent;
import ai.mindconnect.calendar.domain.EventDraft;
import ai.mindconnect.calendar.domain.EventTime;
import ai.mindconnect.calendar.domain.UserCalendar;
import ai.mindconnect.calendar.port.out.CalendarProvider;
import ai.mindconnect.calendar.port.out.CalendarStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Deleting an appointment that repeats: one occurrence, the series, or a question — never the series by surprise. */
class CalendarDeleteToolTest {

    private static final UserId ME = new UserId("me");
    private static final EventTime FIRST = EventTime.at(Instant.parse("2026-09-23T08:00:00Z"),
            Instant.parse("2026-09-23T09:00:00Z"));
    private static final EventTime SECOND = EventTime.at(Instant.parse("2026-09-30T08:00:00Z"),
            Instant.parse("2026-09-30T09:00:00Z"));

    private final Weekly calendar = new Weekly();

    @Test
    void a_recurring_appointment_named_without_occurrence_or_series_is_refused_and_nothing_is_deleted() {
        ToolOutput.Completed done = delete(Map.of("calendar", "main", "id", "w"));

        assertThat(done.failed()).isTrue();
        assertThat(done.text()).contains("recurring").contains("occurrence").contains("series=true");
        assertThat(calendar.deleted).isEmpty();
    }

    @Test
    void with_an_occurrence_as_listed_only_that_one_is_deleted() {
        ToolOutput.Completed done = delete(Map.of("calendar", "main", "id", "w", "occurrence", "2026-09-30 08:00"));

        assertThat(done.failed()).isFalse();
        assertThat(calendar.deleted).containsExactly("w at " + SECOND);
    }

    @Test
    void an_occurrence_the_series_does_not_have_is_refused() {
        ToolOutput.Completed done = delete(Map.of("calendar", "main", "id", "w", "occurrence", "2026-09-30 09:30"));

        assertThat(done.failed()).isTrue();
        assertThat(done.text()).contains("no occurrence starting 2026-09-30 09:30");
        assertThat(calendar.deleted).isEmpty();
    }

    @Test
    void with_series_every_occurrence_is_deleted() {
        ToolOutput.Completed done = delete(Map.of("calendar", "main", "id", "w", "series", true));

        assertThat(done.failed()).isFalse();
        assertThat(done.text()).contains("every occurrence");
        assertThat(calendar.deleted).containsExactly("w");
    }

    @Test
    void the_listing_says_which_appointments_repeat() {
        String listed = run("calendar_events", Map.of("from", "2026-09-22", "to", "2026-10-01")).text();

        assertThat(listed).contains("Jour fixe  [repeats]");
    }

    private ToolOutput.Completed delete(Map<String, Object> args) {
        return run("calendar_delete", args);
    }

    private ToolOutput.Completed run(String name, Map<String, Object> args) {
        ToolConnection work = new ToolConnection() {
            @Override public String key() { return "work"; }
            @Override public String label() { return "Work"; }
            @Override public String provider() { return "memory"; }
            @Override public String value(String field) { return null; }
            @Override public boolean usable() { return true; }
        };
        ConnectionResolver connections = new ConnectionResolver() {
            @Override public List<ToolConnection> getConnections(UserId userId, String provider) { return List.of(work); }
            @Override public Optional<ToolConnection> resolve(UserId userId, String provider, String key) {
                return Optional.of(work);
            }
        };
        return (ToolOutput.Completed) new CalendarToolProvider()
                .bind(new CalendarAccounts(connections, List.of(calendar)), UserTimeZone.fixed(ZoneOffset.UTC))
                .create(new ToolRequest(ToolBinding.of(name), Optional.of(ToolCallScope.detached(ME)))).orElseThrow()
                .execute(ToolCall.of("c", name, args));
    }

    /** A weekly appointment, its occurrences carrying the series' id, as CalDAV lists them. */
    private static final class Weekly implements CalendarStore, CalendarProvider {
        final List<String> deleted = new ArrayList<>();

        private static CalendarEvent at(EventTime when) {
            return new CalendarEvent("w", "main", "Jour fixe", when, null, null, List.of(), null, false, null, true);
        }

        @Override public String provider() { return "memory"; }
        @Override public CalendarStore open(ToolConnection connection) { return this; }
        @Override public List<UserCalendar> calendars() { return List.of(new UserCalendar("main", "Main", null, true, true)); }
        @Override public List<CalendarEvent> events(String calendarId, Instant from, Instant to, int limit) {
            return List.of(at(FIRST), at(SECOND)).stream()
                    .filter(e -> e.when().start().isBefore(to) && e.when().end().isAfter(from)).toList();
        }
        @Override public CalendarEvent read(String calendarId, String eventId) { return at(FIRST); }
        @Override public boolean canCreate() { return true; }
        @Override public String create(EventDraft draft) { throw new UnsupportedOperationException(); }
        @Override public void delete(String calendarId, String eventId) { deleted.add(eventId); }
        @Override public void deleteOccurrence(String calendarId, String eventId, EventTime occurrence) {
            deleted.add(eventId + " at " + occurrence);
        }
        @Override public void close() { }
    }
}
