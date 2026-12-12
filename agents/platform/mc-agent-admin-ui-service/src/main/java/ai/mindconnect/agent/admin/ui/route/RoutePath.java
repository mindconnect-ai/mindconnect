package ai.mindconnect.agent.admin.ui.route;

import java.nio.charset.StandardCharsets;

/**
 * Admin screens: encodes a value as a chat route's path segment, keeping the table row id
 * placeholder.
 */
public final class RoutePath {

    public static final String ROW_ID = "{id}";

    private static final String UNENCODED_IN_PATH = "-._~!$&'()*+,;=:@/";

    private RoutePath() {
    }

    public static String segment(String value) {
        if (ROW_ID.equals(value)) return value;
        StringBuilder encoded = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || UNENCODED_IN_PATH.indexOf(c) >= 0) {
                encoded.append(c);
            } else {
                encoded.append('%').append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
        }
        return encoded.toString();
    }
}
