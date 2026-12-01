package ai.mindconnect.adminui.namespaces;

import ai.mindconnect.adminui.branding.Branding;
import ai.mindconnect.adminui.branding.BrandingProperties;
import ai.mindconnect.adminui.branding.BrandingShellController;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Objects;

/**
 * What somebody sees who signed in but is in no namespace of this address:
 * this installation has nothing for them yet, and somebody has to invite them.
 *
 * <p>A page, not a redirect to the login, which would loop: it says what
 * happened and offers signing out as somebody else (the cookie tells the entry
 * point to go straight to the provider). It wears the host's branding, so
 * somebody turned away from a branded host does not suddenly see another name.
 */
@Controller
public class NoAccessController {

    private static final String HTML = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8";

    private final BrandingProperties branding;
    private final BrandingShellController brandingShellController;

    public NoAccessController(BrandingProperties branding, BrandingShellController brandingShellController) {
        this.branding = Objects.requireNonNull(branding, "branding");
        this.brandingShellController = Objects.requireNonNull(brandingShellController, "brandingShellController");
    }

    @GetMapping(value = NamespaceOnboardingFilter.NO_ACCESS, produces = HTML)
    @ResponseBody
    public ResponseEntity<String> noAccess(HttpServletRequest request, HttpServletResponse response) {
        Branding brand = branding.resolve(request.getServerName());
        response.addCookie(relogin(request));
        String page = brandingShellController.render("static/no-access.html", brand, "No access \u2014 " + brand.title());
        return ResponseEntity.status(403).header("Content-Type", HTML).body(page);
    }

    /**
     * The note to the entry point: whoever leaves this page through its one
     * button is coming back to sign in as somebody else, so send them to the
     * provider rather than to the landing page with its "sign in" button.
     */
    private static Cookie relogin(HttpServletRequest request) {
        Cookie cookie = new Cookie(NamespaceOnboardingFilter.RELOGIN_COOKIE, "1");
        cookie.setPath(request.getContextPath().isEmpty() ? "/" : request.getContextPath());
        cookie.setHttpOnly(true);
        cookie.setSecure(request.isSecure());
        cookie.setMaxAge(600);
        cookie.setAttribute("SameSite", "Lax");
        return cookie;
    }
}
