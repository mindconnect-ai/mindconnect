package ai.mindconnect.shell.starter;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Where a navigation of nobody goes: to the sign-in page, which takes a click. A browser that carries the note of
 * an application that its user just signed out to come back as somebody else goes straight to the provider,
 * where the session has ended and the form appears; the note is cleared as it is read, so this stays one hop.
 * With several providers there is no "the" provider, and the page it is.
 */
class SignInEntryPoint implements AuthenticationEntryPoint {

    static final String AUTHORIZATION = "/oauth2/authorization/";

    private final List<String> providerIds;
    private final List<String> changeOfAccountCookies;

    SignInEntryPoint(List<String> providerIds, List<String> changeOfAccountCookies) {
        this.providerIds = List.copyOf(providerIds);
        this.changeOfAccountCookies = List.copyOf(changeOfAccountCookies);
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException reason)
            throws IOException {
        Optional<Cookie> note = noteOf(request);
        if (note.isEmpty() || providerIds.size() != 1) {
            response.sendRedirect(request.getContextPath() + ShellSignInController.PATH);
            return;
        }
        Cookie cleared = new Cookie(note.get().getName(), "");
        cleared.setPath("/");
        cleared.setMaxAge(0);
        cleared.setHttpOnly(true);
        cleared.setSecure(request.isSecure());
        response.addCookie(cleared);
        response.sendRedirect(request.getContextPath() + AUTHORIZATION + providerIds.get(0));
    }

    private Optional<Cookie> noteOf(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return Optional.empty();
        return List.of(cookies).stream().filter(cookie -> changeOfAccountCookies.contains(cookie.getName())).findFirst();
    }
}
