package ai.mindconnect.plugin;

/**
 * A setting's value that is never shown, such as a password: {@link #toString()} masks it, and the
 * setting it is read under is a {@linkplain ai.mindconnect.plugin.Setting#secret() secret} one.
 */
public record Secret(String value) {

    @Override
    public String toString() {
        return "******";
    }
}
