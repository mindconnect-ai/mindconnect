package ai.mindconnect.filestore;

import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Identifies a stored file: lower-case letters, digits, {@code . _ -},
 * starting with a letter or digit, at most 128 characters — the rule of the
 * agents' ids, so a file id can stand wherever they reference one.
 */
public record FileId(@JsonValue String value) {

    private static final Pattern VALUE = Pattern.compile("[a-z0-9][a-z0-9._-]{0,127}");

    public FileId {
        if (value == null || !VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Id value '" + value + "' is not a valid id: use lower-case letters, digits, "
                    + "'.', '_' or '-', start with a letter or digit, at most 128 characters");
        }
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static FileId of(String value) {
        return new FileId(value);
    }

    /** A fresh, unique id in the form every store hands out: {@code file-} and 20 hex digits. */
    public static FileId random() {
        return new FileId("file-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
    }

    @Override
    public String toString() {
        return value;
    }
}
