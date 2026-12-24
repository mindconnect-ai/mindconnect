package ai.mindconnect.shell.starter;

import java.util.List;
import java.util.Optional;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/**
 * What an application adds to the shell's security, so it needs no filter chain of its own: filters, headers,
 * addresses anybody may ask for. Called before the shell puts its own rules on the chain, so a rule of the
 * application for one address comes ahead of the shell's rule for all of them.
 */
public interface ShellSecurityCustomizer {

    /** The chain of the browser, whether people sign in or everybody is the configured user. */
    default void browser(HttpSecurity http) throws Exception {
    }

    /** The chain of the REST APIs; there is one only where people sign in. */
    default void api(HttpSecurity http) throws Exception {
    }

    /** Addresses that sign out besides the shell's own, for pages of the application that link to one. */
    default List<String> signOutAddresses() {
        return List.of();
    }

    /**
     * The cookie by which the application notes that its user signs out to come back as somebody else; the
     * shell then skips its sign-in page once and clears the cookie.
     */
    default Optional<String> changeOfAccountCookie() {
        return Optional.empty();
    }
}
