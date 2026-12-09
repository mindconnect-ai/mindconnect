package ai.mindconnect.calendar.caldav;

import ai.mindconnect.calendar.domain.CalendarEvent;
import ai.mindconnect.calendar.domain.EventDraft;
import ai.mindconnect.calendar.domain.EventTime;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * As much of iCalendar as an appointment is: reading a {@code VEVENT} into a
 * {@link CalendarEvent} and writing one back.
 *
 * <p><b>Not a calendar library.</b> Recurrence rules, time-zone definitions
 * and journals are left where they are: a recurring appointment is read as
 * the occurrences the server expanded for a period, and changing an
 * appointment {@linkplain #patch patches} the file the server holds — only
 * the lines the {@link EventDraft} actually changes are rewritten, so a rule,
 * an exception date, an alarm or a line this class has never heard of
 * survives the change. Only a new appointment is written from scratch. The
 * reader is deliberately forgiving; every provider writes this format a
 * little differently.
 *
 * <p><b>Reminders are {@code VALARM}s.</b> Each one is read as minutes before
 * the start when its {@code TRIGGER} is a duration relative to the start —
 * {@code -PT10M}, {@code -P1D}, {@code PT0S}; an alarm at a fixed moment,
 * one relative to the end, one after the start and Apple's
 * {@code ACTION:NONE} placeholder are not reminders in that sense and are
 * not listed. They are written as {@code ACTION:DISPLAY} with
 * {@code TRIGGER:-PT<n>M}, and a change that names reminders replaces every
 * alarm of the appointment with them — the only way "these reminders, and no
 * others" can be true of the file afterwards.
 */
final class ICalendar {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT);
    private static final DateTimeFormatter LOCAL =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT);

    private ICalendar() { }

    /**
     * The appointments in one {@code VCALENDAR} text.
     *
     * @param calendarId what the events are filed under here
     * @param id         the id this resource has for the store (its href), used
     *                   when the {@code VEVENT} carries no {@code UID}
     * @param local      the zone of the person reading: a time that names none
     *                   ("floating", RFC 5545 3.3.5) is that person's local time
     */
    static List<CalendarEvent> events(String ical, String calendarId, String id, ZoneId local) {
        List<CalendarEvent> events = new ArrayList<>();
        for (String block : blocks(unfold(ical))) {
            CalendarEvent event = event(block, calendarId, id, local);
            if (event != null) events.add(event);
        }
        return events;
    }

    /**
     * The appointment a resource is about: the series itself rather than one
     * of its changed occurrences (a {@code VEVENT} with a
     * {@code RECURRENCE-ID}), or null when it holds none.
     */
    static CalendarEvent master(String ical, String calendarId, String id, ZoneId local) {
        CalendarEvent first = null;
        for (String block : blocks(unfold(ical))) {
            CalendarEvent event = event(block, calendarId, id, local);
            if (event == null) continue;
            if (value(block, "RECURRENCE-ID") == null) return event;
            if (first == null) first = event;
        }
        return first;
    }

    private static CalendarEvent event(String block, String calendarId, String id, ZoneId local) {
        // An alarm has a DESCRIPTION, a DURATION, an ATTENDEE of its own; none
        // of them is the appointment's.
        Parts parts = parts(block);
        String own = parts.own();
        String uid = value(own, "UID");
        String summary = value(own, "SUMMARY");
        EventTime when = when(own, local);
        if (when == null) return null;
        List<String> attendees = new ArrayList<>();
        for (String line : lines(own, "ATTENDEE")) {
            String address = address(line);
            if (address != null) attendees.add(address);
        }
        String organiser = address(firstLine(own, "ORGANIZER"));
        boolean cancelled = "CANCELLED".equalsIgnoreCase(value(own, "STATUS"));
        // The series itself, or one of its occurrences as the server expands them: either way the UID is the series'.
        boolean recurring = value(own, "RRULE") != null || value(own, "RDATE") != null
                || value(own, "RECURRENCE-ID") != null;
        return new CalendarEvent(uid == null || uid.isBlank() ? id : uid, calendarId,
                summary == null || summary.isBlank() ? "(no title)" : text(summary),
                when, text(value(own, "LOCATION")), organiser, attendees,
                text(value(own, "DESCRIPTION")), cancelled, reminders(parts.alarms()), recurring);
    }

    /** A {@code VEVENT}'s own lines, and apart from them each {@code VALARM} nested in it. */
    private record Parts(String own, List<String> alarms) { }

    private static Parts parts(String block) {
        StringBuilder own = new StringBuilder();
        List<String> alarms = new ArrayList<>();
        StringBuilder nested = null;
        int depth = 0;
        boolean opened = false;
        for (String line : block.split("\n")) {
            String flat = line.strip();
            String upper = flat.toUpperCase(Locale.ROOT);
            if (!opened && depth == 0 && upper.startsWith("BEGIN:VEVENT")) {
                opened = true;
                own.append(line).append('\n');
            } else if (upper.startsWith("BEGIN:")) {
                if (depth++ == 0) nested = new StringBuilder();
                nested.append(flat).append('\n');
            } else if (depth > 0) {
                nested.append(flat).append('\n');
                if (upper.startsWith("END:") && --depth == 0) {
                    if (nested.toString().toUpperCase(Locale.ROOT).startsWith("BEGIN:VALARM")) {
                        alarms.add(nested.toString());
                    }
                    nested = null;
                }
            } else {
                own.append(line).append('\n');
            }
        }
        return new Parts(own.toString(), alarms);
    }

    /** The alarms that are reminders — minutes before the start — shortest first. */
    private static List<Integer> reminders(List<String> alarms) {
        List<Integer> minutes = new ArrayList<>();
        for (String alarm : alarms) {
            if ("NONE".equalsIgnoreCase(value(alarm, "ACTION"))) continue;
            Integer m = minutesBefore(firstLine(alarm, "TRIGGER"));
            if (m != null) minutes.add(m);
        }
        return minutes;
    }

    /**
     * A {@code TRIGGER} line as minutes before the start, or null when it is
     * not one: a fixed moment ({@code VALUE=DATE-TIME}), relative to the end
     * ({@code RELATED=END}), or after the start.
     */
    static Integer minutesBefore(String trigger) {
        if (trigger == null) return null;
        int colon = trigger.indexOf(':');
        String params = colon < 0 ? "" : trigger.substring(0, colon).toUpperCase(Locale.ROOT);
        if (params.contains("VALUE=DATE-TIME") || params.contains("RELATED=END")) return null;
        Length length = length(valueOf(trigger));
        if (length == null) return null;
        long seconds = length.days() * 86_400 + length.seconds();
        if (seconds > 0 || -seconds / 60 > Integer.MAX_VALUE) return null;
        return (int) (-seconds / 60);
    }

    /**
     * {@code DTSTART}/{@code DTEND} as a period — a day, or a time and its end.
     * An appointment may say how long it is instead of when it ends
     * ({@code DURATION}, RFC 5545 3.8.2.5); only when it says neither does it
     * last a day, or an hour.
     */
    private static EventTime when(String block, ZoneId local) {
        String start = firstLine(block, "DTSTART");
        if (start == null) return null;
        String end = firstLine(block, "DTEND");
        Length length = end == null ? length(value(block, "DURATION")) : null;
        if (isDate(start)) {
            LocalDate first = day(valueOf(start));
            if (first == null) return null;
            // iCalendar's DTEND of an all-day event is the morning after it.
            LocalDate afterLast = end != null ? day(valueOf(end))
                    : length != null ? first.plusDays(length.days() + length.seconds() / 86_400) : null;
            LocalDate last = afterLast == null || !afterLast.isAfter(first) ? first : afterLast.minusDays(1);
            return EventTime.on(first, last);
        }
        Instant from = instant(start, local);
        if (from == null) return null;
        Instant to = end != null ? instant(end, local)
                : length != null ? from.atZone(zoneOfValue(start, local)).plusDays(length.days())
                        .plusSeconds(length.seconds()).toInstant()
                : null;
        return EventTime.at(from, to == null || !to.isAfter(from) ? from.plusSeconds(3600) : to);
    }

    /**
     * An iCalendar duration — {@code PT30M}, {@code P3D}, {@code P1W},
     * {@code P1DT2H30M} — as days and seconds, or null when it is none. Days
     * stay days rather than 24 hours: the format counts a day across a clock
     * change as the same time on the next date.
     */
    static Length length(String value) {
        if (value == null) return null;
        java.util.regex.Matcher m = DURATION.matcher(value.strip());
        if (!m.matches()) return null;
        if (m.group(2) == null && m.group(3) == null && m.group(4) == null
                && m.group(5) == null && m.group(6) == null) {
            return null;
        }
        long days = m.group(2) != null ? 7 * Long.parseLong(m.group(2)) : number(m.group(3));
        long seconds = number(m.group(4)) * 3600 + number(m.group(5)) * 60 + number(m.group(6));
        return "-".equals(m.group(1)) ? new Length(-days, -seconds) : new Length(days, seconds);
    }

    /** A duration as the format counts it: whole days, and the time on top of them. */
    record Length(long days, long seconds) { }

    private static final java.util.regex.Pattern DURATION = java.util.regex.Pattern.compile(
            "([+-])?P(?:(\\d+)W|(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?)",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private static long number(String digits) {
        return digits == null ? 0 : Long.parseLong(digits);
    }

    /** {@code draft} as a whole {@code VCALENDAR}, ready to be PUT. */
    static String write(EventDraft draft, String uid) {
        StringBuilder out = new StringBuilder()
                .append("BEGIN:VCALENDAR\r\n")
                .append("VERSION:2.0\r\n")
                .append("PRODID:-//mindconnect//calendar//EN\r\n")
                .append("BEGIN:VEVENT\r\n")
                .append("UID:").append(uid).append("\r\n")
                .append("DTSTAMP:").append(STAMP.format(Instant.now())).append("\r\n");
        times(out, draft.when());
        line(out, "SUMMARY", draft.title());
        line(out, "LOCATION", draft.location());
        line(out, "DESCRIPTION", draft.notes());
        for (String attendee : draft.attendees() == null ? List.<String>of() : draft.attendees()) {
            if (attendee != null && !attendee.isBlank()) {
                out.append("ATTENDEE;ROLE=REQ-PARTICIPANT:mailto:").append(attendee.strip()).append("\r\n");
            }
        }
        alarms(out, draft);
        return out.append("END:VEVENT\r\n").append("END:VCALENDAR\r\n").toString();
    }

    /**
     * {@code original} — the resource as the server holds it — with the
     * changes {@code draft} makes to its appointment, and nothing else.
     *
     * <p>A PUT replaces the whole file, and a draft knows only title, time,
     * place, notes, attendees and reminders. Writing the file from the draft would drop
     * everything else: the recurrence rule and its exception dates (a weekly
     * meeting would become a single one), changed occurrences, alarms,
     * time-zone definitions, an attendee's answer. So the series' own
     * {@code VEVENT} is edited line by line: a property the draft leaves as
     * it was keeps its line — parameters and all — a changed one is written
     * anew, an attendee still invited keeps their {@code PARTSTAT}.
     * {@code DTSTAMP}, {@code LAST-MODIFIED} and {@code SEQUENCE} say that it
     * changed. Reminders the draft names replace every {@code VALARM} of that
     * {@code VEVENT}; with none named (null) its alarms are kept as they are.
     *
     * @throws CalDavException when the draft moves a recurring appointment:
     *         the draft cannot say whether it means the one occurrence or the
     *         whole series, and moving the series' start would drop every
     *         occurrence before the new one
     */
    static String patch(String original, EventDraft draft, ZoneId local) {
        List<String> raw = logicalLines(original);
        int begin = -1;
        int end = -1;
        int fallbackBegin = -1;
        int fallbackEnd = -1;
        for (int i = 0; i < raw.size(); i++) {
            if (!unfoldedName(raw.get(i)).equals("BEGIN") || !valueOf(unfold(raw.get(i))).equalsIgnoreCase("VEVENT")) {
                continue;
            }
            int close = closing(raw, i);
            if (close < 0) break;
            if (fallbackBegin < 0) {
                fallbackBegin = i;
                fallbackEnd = close;
            }
            if (topLevel(raw, i, close).stream().noneMatch(n -> unfoldedName(raw.get(n)).equals("RECURRENCE-ID"))) {
                begin = i;
                end = close;
                break;
            }
            i = close;
        }
        if (begin < 0) {
            begin = fallbackBegin;
            end = fallbackEnd;
        }
        if (begin < 0) throw new CalDavException("The appointment on the server has no VEVENT to change.", 0, null);

        List<Integer> own = topLevel(raw, begin, end);
        StringBuilder flat = new StringBuilder();
        for (int n : own) flat.append(unfold(raw.get(n))).append('\n');
        CalendarEvent was = event(flat.toString(), "", "", local);
        if (was == null) throw new CalDavException("The appointment on the server has no start to change.", 0, null);
        boolean recurring = own.stream().map(n -> unfoldedName(raw.get(n)))
                .anyMatch(n -> n.equals("RRULE") || n.equals("RDATE"));

        boolean moved = !draft.when().equals(was.when());
        if (moved && recurring) {
            throw new CalDavException("\"" + was.title() + "\" is a recurring appointment. Moving it here would "
                    + "move the whole series and drop its earlier occurrences — change its time in the "
                    + "calendar app instead. Title, place, notes and attendees can be changed here.", 0, null);
        }
        boolean retitled = !Objects.equals(blankless(draft.title()), blankless(was.title()));
        boolean relocated = !Objects.equals(blankless(draft.location()), blankless(was.location()));
        boolean renoted = !Objects.equals(blankless(draft.notes()), blankless(was.notes()));
        java.util.Set<String> invited = new java.util.LinkedHashSet<>();
        for (String a : draft.attendees()) {
            if (a != null && !a.isBlank()) invited.add(a.strip().toLowerCase(Locale.ROOT));
        }
        java.util.Set<String> before = new java.util.LinkedHashSet<>();
        for (String a : was.attendees()) before.add(a.toLowerCase(Locale.ROOT));
        boolean reinvited = !invited.equals(before);

        long sequence = 0;
        java.util.Set<Integer> dropped = new java.util.HashSet<>();
        for (int n : own) {
            String line = raw.get(n);
            String name = unfoldedName(line);
            switch (name) {
                case "DTSTAMP", "LAST-MODIFIED" -> dropped.add(n);
                case "SEQUENCE" -> {
                    dropped.add(n);
                    try {
                        sequence = Long.parseLong(valueOf(unfold(line)));
                    } catch (NumberFormatException e) {
                        sequence = 0;
                    }
                }
                case "DTSTART", "DTEND", "DURATION" -> {
                    if (moved) dropped.add(n);
                }
                case "SUMMARY" -> {
                    if (retitled) dropped.add(n);
                }
                case "LOCATION" -> {
                    if (relocated) dropped.add(n);
                }
                case "DESCRIPTION" -> {
                    if (renoted) dropped.add(n);
                }
                case "ATTENDEE" -> {
                    String address = address(unfold(line));
                    if (reinvited && (address == null || !invited.contains(address.toLowerCase(Locale.ROOT)))) {
                        dropped.add(n);
                    }
                }
                default -> { }
            }
        }

        StringBuilder added = new StringBuilder();
        String now = STAMP.format(Instant.now());
        added.append("DTSTAMP:").append(now).append("\r\n")
                .append("LAST-MODIFIED:").append(now).append("\r\n")
                .append("SEQUENCE:").append(sequence + 1).append("\r\n");
        if (moved) times(added, draft.when());
        if (retitled) line(added, "SUMMARY", draft.title());
        if (relocated) line(added, "LOCATION", draft.location());
        if (renoted) line(added, "DESCRIPTION", draft.notes());
        if (reinvited) {
            for (String address : invited) {
                if (!before.contains(address)) {
                    added.append("ATTENDEE;ROLE=REQ-PARTICIPANT:mailto:").append(address).append("\r\n");
                }
            }
        }

        // New reminders replace the old alarms, all of them: "these and no
        // others" is what a list of reminders says.
        StringBuilder reminded = new StringBuilder();
        if (draft.reminders() != null) {
            for (int i = begin + 1; i < end; i++) {
                if (!unfoldedName(raw.get(i)).equals("BEGIN")) continue;
                int close = closing(raw, i);
                if (close < 0 || close > end) break;
                if (valueOf(unfold(raw.get(i))).equalsIgnoreCase("VALARM")) {
                    for (int n = i; n <= close; n++) dropped.add(n);
                }
                i = close;
            }
            alarms(reminded, draft);
        }

        // Properties come before the alarms inside a VEVENT (RFC 5545, 3.6.1).
        int alarms = end;
        for (int i = begin + 1; i < end; i++) {
            if (unfoldedName(raw.get(i)).equals("BEGIN")) {
                alarms = i;
                break;
            }
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.size(); i++) {
            if (i == alarms) out.append(added);
            if (i == end) out.append(reminded);
            if (!dropped.contains(i)) out.append(raw.get(i)).append("\r\n");
        }
        return out.toString();
    }

    /**
     * The series without one occurrence: an {@code EXDATE} in the series'
     * {@code VEVENT}, and the occurrence's own {@code VEVENT} taken out when
     * it was changed on its own. Everything else stays as the server holds it.
     *
     * <p>An occurrence changed on its own is matched by where it is now or by
     * the {@code RECURRENCE-ID} it replaces, and that {@code RECURRENCE-ID} is
     * what is excluded; any other by its start, written as the series'
     * {@code DTSTART} is — a day, UTC, in its {@code TZID}, or floating.
     *
     * @param occurrence the occurrence as the server listed it
     * @throws CalDavException when the file holds no recurring series
     */
    static String exclude(String original, EventTime occurrence, ZoneId local) {
        List<String> raw = logicalLines(original);
        int masterStart = -1;
        String exdate = null;
        java.util.Set<Integer> dropped = new java.util.HashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            if (!unfoldedName(raw.get(i)).equals("BEGIN") || !valueOf(unfold(raw.get(i))).equalsIgnoreCase("VEVENT")) {
                continue;
            }
            int close = closing(raw, i);
            if (close < 0) break;
            StringBuilder flat = new StringBuilder();
            String recurrenceId = null;
            String start = null;
            int startAt = -1;
            boolean rule = false;
            for (int n : topLevel(raw, i, close)) {
                String line = unfold(raw.get(n));
                flat.append(line).append('\n');
                switch (unfoldedName(line)) {
                    case "RECURRENCE-ID" -> recurrenceId = line;
                    case "DTSTART" -> {
                        start = line;
                        startAt = n;
                    }
                    case "RRULE", "RDATE" -> rule = true;
                    default -> { }
                }
            }
            if (recurrenceId == null) {
                if (rule && startAt >= 0) {
                    masterStart = startAt;
                    if (exdate == null) exdate = exdateLike(start, occurrence, local);
                }
            } else {
                CalendarEvent changed = event(flat.toString(), "", "", local);
                boolean replaces = isDate(recurrenceId) ? occurrence.allDay()
                        && Objects.equals(day(valueOf(recurrenceId)), occurrence.startDate())
                        : !occurrence.allDay() && Objects.equals(instant(recurrenceId, local), occurrence.start());
                if (replaces || changed != null && changed.when().equals(occurrence)) {
                    exdate = "EXDATE" + recurrenceId.substring("RECURRENCE-ID".length());
                    for (int n = i; n <= close; n++) dropped.add(n);
                }
            }
            i = close;
        }
        if (masterStart < 0) {
            throw new CalDavException("The appointment on the server is not a recurring series.", 0, null);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.size(); i++) {
            if (!dropped.contains(i)) out.append(raw.get(i)).append("\r\n");
            if (i == masterStart) out.append(exdate).append("\r\n");
        }
        return out.toString();
    }

    /** An {@code EXDATE} for {@code occurrence} written the way {@code dtstart} writes the series' start. */
    private static String exdateLike(String dtstart, EventTime occurrence, ZoneId local) {
        if (isDate(dtstart)) {
            return "EXDATE;VALUE=DATE:" + DAY.format(occurrence.allDay() ? occurrence.startDate()
                    : occurrence.start().atZone(local).toLocalDate());
        }
        Instant start = occurrence.allDay() ? occurrence.startDate().atStartOfDay(local).toInstant() : occurrence.start();
        if (valueOf(dtstart).endsWith("Z")) return "EXDATE:" + STAMP.format(start);
        ZoneId zone = zoneOf(dtstart, local);
        String name = dtstart.substring(0, dtstart.indexOf(':'));
        int at = name.toUpperCase(Locale.ROOT).indexOf(";TZID=");
        int end = at < 0 ? -1 : name.indexOf(';', at + 1);
        String tzid = at < 0 ? "" : name.substring(at, end < 0 ? name.length() : end);
        return "EXDATE" + tzid + ":" + LOCAL.format(start.atZone(zone));
    }

    /**
     * A {@code VALARM} per reminder of {@code draft}: a popup, so many minutes
     * before the start. {@code DESCRIPTION} is required of a display alarm
     * (RFC 5545, 3.6.6); the appointment's title is what it shows.
     */
    private static void alarms(StringBuilder out, EventDraft draft) {
        if (draft.reminders() == null) return;
        for (int minutes : draft.reminders()) {
            out.append("BEGIN:VALARM\r\n").append("ACTION:DISPLAY\r\n");
            line(out, "DESCRIPTION", draft.title());
            out.append("TRIGGER:-PT").append(minutes).append("M\r\n").append("END:VALARM\r\n");
        }
    }

    private static void times(StringBuilder out, EventTime when) {
        if (when.allDay()) {
            out.append("DTSTART;VALUE=DATE:").append(DAY.format(when.startDate())).append("\r\n")
                    .append("DTEND;VALUE=DATE:").append(DAY.format(when.endDate().plusDays(1))).append("\r\n");
        } else {
            out.append("DTSTART:").append(STAMP.format(when.start())).append("\r\n")
                    .append("DTEND:").append(STAMP.format(when.end())).append("\r\n");
        }
    }

    private static String blankless(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** The content lines of {@code ical}, each still folded the way the server wrote it. */
    private static List<String> logicalLines(String ical) {
        List<String> lines = new ArrayList<>();
        for (String line : (ical == null ? "" : ical).replace("\r\n", "\n").split("\n")) {
            if (!lines.isEmpty() && !line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t')) {
                lines.set(lines.size() - 1, lines.get(lines.size() - 1) + "\r\n" + line);
            } else if (!line.isBlank()) {
                lines.add(line);
            }
        }
        return lines;
    }

    /** The {@code END:VEVENT} that closes the {@code BEGIN:VEVENT} at {@code begin}, or -1. */
    private static int closing(List<String> raw, int begin) {
        int depth = 0;
        for (int i = begin; i < raw.size(); i++) {
            String name = unfoldedName(raw.get(i));
            if (name.equals("BEGIN")) depth++;
            if (name.equals("END") && --depth == 0) return i;
        }
        return -1;
    }

    /** Which lines between {@code begin} and {@code end} belong to the VEVENT itself, not to an alarm in it. */
    private static List<Integer> topLevel(List<String> raw, int begin, int end) {
        List<Integer> own = new ArrayList<>();
        int depth = 0;
        for (int i = begin + 1; i < end; i++) {
            String name = unfoldedName(raw.get(i));
            if (name.equals("BEGIN")) depth++;
            else if (name.equals("END")) depth--;
            else if (depth == 0) own.add(i);
        }
        return own;
    }

    /** A content line's name, upper case — what is before the first {@code ;} or {@code :}. */
    private static String unfoldedName(String line) {
        String flat = unfold(line).strip();
        int end = flat.length();
        for (int i = 0; i < flat.length(); i++) {
            char c = flat.charAt(i);
            if (c == ';' || c == ':') {
                end = i;
                break;
            }
        }
        return flat.substring(0, end).toUpperCase(Locale.ROOT);
    }

    private static void line(StringBuilder out, String name, String value) {
        if (value == null || value.isBlank()) return;
        out.append(name).append(':')
                .append(value.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;"))
                .append("\r\n");
    }

    /** Lines are folded at 75 characters and continue with a space; put them back together. */
    static String unfold(String ical) {
        return ical == null ? "" : ical.replace("\r\n", "\n").replaceAll("\n[ \t]", "");
    }

    /** The {@code VEVENT}s, without the calendar around them. */
    private static List<String> blocks(String ical) {
        List<String> blocks = new ArrayList<>();
        int at = 0;
        while (true) {
            int start = ical.indexOf("BEGIN:VEVENT", at);
            if (start < 0) break;
            int end = ical.indexOf("END:VEVENT", start);
            if (end < 0) break;
            blocks.add(ical.substring(start, end));
            at = end + 1;
        }
        return blocks;
    }

    private static List<String> lines(String block, String name) {
        List<String> found = new ArrayList<>();
        for (String line : block.split("\n")) {
            String trimmed = line.strip();
            if (trimmed.regionMatches(true, 0, name, 0, name.length())) {
                int after = name.length();
                if (after < trimmed.length() && (trimmed.charAt(after) == ':' || trimmed.charAt(after) == ';')) {
                    found.add(trimmed);
                }
            }
        }
        return found;
    }

    private static String firstLine(String block, String name) {
        List<String> found = lines(block, name);
        return found.isEmpty() ? null : found.get(0);
    }

    private static String value(String block, String name) {
        String line = firstLine(block, name);
        return line == null ? null : valueOf(line);
    }

    /** What is after the colon — the parameters between the name and it are not values. */
    private static String valueOf(String line) {
        int colon = line.indexOf(':');
        return colon < 0 ? "" : line.substring(colon + 1).strip();
    }

    /** {@code \n}, {@code \,} and {@code \;} are escapes in this format. */
    private static String text(String value) {
        if (value == null) return null;
        String plain = value.replace("\\n", "\n").replace("\\N", "\n")
                .replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\");
        return plain.isBlank() ? null : plain;
    }

    private static boolean isDate(String line) {
        String upper = line.toUpperCase(Locale.ROOT);
        return upper.contains("VALUE=DATE") && !upper.contains("VALUE=DATE-TIME")
                || valueOf(line).length() == 8;
    }

    private static LocalDate day(String value) {
        try {
            return LocalDate.parse(value.substring(0, Math.min(8, value.length())), DAY);
        } catch (DateTimeParseException | StringIndexOutOfBoundsException e) {
            return null;
        }
    }

    /**
     * A moment: {@code …Z} is UTC, a {@code TZID} parameter names a zone, and
     * a bare local time is read in {@code local}, the reader's zone.
     */
    private static Instant instant(String line, ZoneId local) {
        String value = valueOf(line);
        try {
            if (value.endsWith("Z")) {
                return LocalDateTime.parse(value.substring(0, value.length() - 1), LOCAL).toInstant(ZoneOffset.UTC);
            }
            ZoneId zone = zoneOf(line, local);
            return LocalDateTime.parse(value, LOCAL).atZone(zone).toInstant();
        } catch (DateTimeParseException e) {
            LocalDate day = day(value);
            return day == null ? null : day.atStartOfDay(local).toInstant();
        }
    }

    /** The zone a date-time line is in: UTC for {@code …Z}, else its {@code TZID} or {@code local}. */
    private static ZoneId zoneOfValue(String line, ZoneId local) {
        return valueOf(line).endsWith("Z") ? ZoneOffset.UTC : zoneOf(line, local);
    }

    private static ZoneId zoneOf(String line, ZoneId local) {
        int at = line.toUpperCase(Locale.ROOT).indexOf("TZID=");
        if (at < 0) return local;
        String rest = line.substring(at + 5);
        int end = rest.indexOf(':');
        int semicolon = rest.indexOf(';');
        if (semicolon >= 0 && (end < 0 || semicolon < end)) end = semicolon;
        String name = (end < 0 ? rest : rest.substring(0, end)).replace("\"", "").strip();
        try {
            return ZoneId.of(name);
        } catch (RuntimeException e) {
            return local;
        }
    }

    /** The address of an {@code ATTENDEE} or {@code ORGANIZER} line. */
    private static String address(String line) {
        if (line == null) return null;
        String value = valueOf(line);
        String address = value.toLowerCase(Locale.ROOT).startsWith("mailto:") ? value.substring(7) : value;
        return address.isBlank() ? null : address.strip();
    }
}
