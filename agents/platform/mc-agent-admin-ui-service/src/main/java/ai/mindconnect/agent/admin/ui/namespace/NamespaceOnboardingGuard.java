package ai.mindconnect.agent.admin.ui.namespace;

import java.util.List;
import java.util.Objects;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
import ai.mindconnect.agent.admin.namespace.OpenPathMatcher;

/**
 * Admin UI namespaces: decides which requests wait for the namespace onboarding of their signed-in user, and
 * whether the onboarding turns that user away as somebody who is in no namespace. The host runs it once per
 * signed-in session and sends a browser it turns away to {@link #NO_ACCESS}.
 */
public final class NamespaceOnboardingGuard {

    public static final String NO_ACCESS = NoAccessUiService.PAGE;

    /** The session attribute a host notes a finished onboarding under. */
    public static final String ONBOARDED_SESSION_ATTRIBUTE = "mindconnect.namespace.onboarded";

    private static final List<String> OPEN_WITHOUT_NAMESPACE = List.of(
            NO_ACCESS, "/admin/logout", "/logout", "/login", "/error",
            "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/", "/favicon.ico",
            "/.well-known/");

    private final NamespaceOnboarding onboarding;

    public NamespaceOnboardingGuard(NamespaceOnboarding onboarding) {
        this.onboarding = Objects.requireNonNull(onboarding, "onboarding");
    }

    /** Whether {@code method path} answers without its user having been onboarded. */
    public static boolean isOpen(String method, String path) {
        return !path.equals("/") && OpenPathMatcher.matches(method, path, OPEN_WITHOUT_NAMESPACE);
    }

    /** Onboards {@code user} at the address {@code host}; true when they are in no namespace it serves. */
    public boolean turnsAway(UserId user, String host) {
        return onboarding.onboard(user, host) == NamespaceOnboarding.Outcome.NO_NAMESPACE;
    }
}
