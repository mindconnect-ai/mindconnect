package ai.mindconnect.workflow.admin.ui;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Workflow admin UI: how a run's times and values read on the screens; times to the millisecond, since most steps finish inside one. */
final class RunText {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private RunText() {
    }

    static String stamp(long epochMillis) {
        return epochMillis <= 0 ? "—" : STAMP.format(Instant.ofEpochMilli(epochMillis));
    }

    static String valueOrDash(String value) {
        return value == null || value.isBlank() || "null".equals(value) ? "—" : value;
    }
}
