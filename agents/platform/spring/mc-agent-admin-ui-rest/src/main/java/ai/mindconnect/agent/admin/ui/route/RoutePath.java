package ai.mindconnect.agent.admin.ui.route;

import java.nio.charset.StandardCharsets;

/**
 * What the routes put into a URL: values encoded as a path or a query parameter wants them, and the id a table row
 * fills in.
 */
public final class RoutePath {

    /** Stands for the id a table row fills in itself: it stays as it is in the URL. */
    public static final String ROW_ID = "{id}";

    /** What a path keeps unencoded besides letters and digits, as RFC 3986 allows in a path. */
    private static final String KEPT = "-._~!$&'()*+,;=:@/";
    /** What a query parameter's value keeps besides letters and digits: what a path keeps, less {@code &} and {@code =}, plus {@code ?}. */
    private static final String KEPT_IN_QUERY = "-._~!$'()*+,;:@/?";

    private RoutePath() {
    }

    /** {@code value} percent-encoded as UTF-8 where a path does not allow it; {@link #ROW_ID} as it is. */
    public static String segment(String value) {
        if (ROW_ID.equals(value)) return value;
        return encoded(value, KEPT);
    }

    /** {@code value} percent-encoded as UTF-8 where the value of a query parameter does not allow it. */
    public static String query(String value) {
        return encoded(value, KEPT_IN_QUERY);
    }

    private static String encoded(String value, String kept) {
        StringBuilder encoded = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || kept.indexOf(c) >= 0) {
                encoded.append(c);
            } else {
                encoded.append('%').append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
        }
        return encoded.toString();
    }
}
