package ai.mindconnect.shell.frame;

import java.util.Objects;

/** What only the host knows about itself: how it is branded and whether people sign in. */
public record ShellHost(ShellBranding branding, SignIn signIn) {

    public enum SignIn { REQUIRED, NONE }

    public ShellHost {
        Objects.requireNonNull(branding, "branding");
        Objects.requireNonNull(signIn, "signIn");
    }

    public boolean signInRequired() {
        return signIn == SignIn.REQUIRED;
    }
}
