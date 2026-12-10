package ai.mindconnect.plugin.setting;

/**
 * A setting's value that is never shown, such as a password: {@link #toString()} masks it, and the
 * setting it is read under is a {@linkplain ai.mindconnect.plugin.setting.Setting#secret() secret} one.
 */
public record Secret(String value) {

    /** {@code value}, masked. */
    public static Secret of(String value) {
        return new Secret(value);
    }

    @Override
    public String toString() {
        return "******";
    }
}
