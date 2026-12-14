package ai.mindconnect.agent.admin.ui.rest.web;

import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.AdminRequest;

/** Admin UI web layer: the request being answered, read from the servlet request and the signed-in OIDC user. */
public final class ServletAdminRequest implements AdminRequest {

    @Override
    public String addressBarHostOrNull() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }

    @Override
    public String baseUrl() {
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException outsideARequest) {
            return "https://<host>";
        }
    }

    @Override
    public Optional<UserId> signedInUser() {
        return signedInOidcUser().map(OidcUser::getPreferredUsername).filter(name -> !name.isBlank()).map(UserId::of);
    }

    @Override
    public String signedInUserName() {
        return signedInOidcUser().map(ServletAdminRequest::displayName).orElse("user");
    }

    private static String displayName(OidcUser user) {
        String name = user.getPreferredUsername();
        if (name == null || name.isBlank()) name = user.getFullName();
        return name == null || name.isBlank() ? "user" : name;
    }

    private static Optional<OidcUser> signedInOidcUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof OidcUser user ? Optional.of(user) : Optional.empty();
    }
}
