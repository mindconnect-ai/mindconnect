package ai.mindconnect.shell.frame;

import java.util.Objects;
import java.util.Optional;

/**
 * What only the host knows about itself: how it is branded, whether people sign in, and the browser module that
 * starts the renderer where the applications need more of it than the shell's own start gives.
 */
public record ShellHost(ShellBranding branding, SignIn signIn, Optional<String> bootModule) {

    public enum SignIn { REQUIRED, NONE }

    public ShellHost {
        Objects.requireNonNull(branding, "branding");
        Objects.requireNonNull(signIn, "signIn");
        Objects.requireNonNull(bootModule, "bootModule");
    }

    public boolean signInRequired() {
        return signIn == SignIn.REQUIRED;
    }
}
