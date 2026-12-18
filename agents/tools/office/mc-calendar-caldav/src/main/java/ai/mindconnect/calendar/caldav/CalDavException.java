package ai.mindconnect.calendar.caldav;

import ai.mindconnect.calendar.domain.CalendarStoreException;

/** What the server said, in a sentence the person who owns the calendar can act on. */
public class CalDavException extends CalendarStoreException {

    /** The HTTP status the server answered with, or 0 when it did not answer at all. */
    private final int status;

    /** @param cause what failed below, or {@code null} */
    public CalDavException(String message, int status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /** The HTTP status behind this, or 0 — a 404 is a question the store can ask again differently. */
    public int status() {
        return status;
    }
}
