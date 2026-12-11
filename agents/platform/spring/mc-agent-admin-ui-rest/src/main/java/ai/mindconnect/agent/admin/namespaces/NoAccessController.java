package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.branding.BrandingShellController;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.net.URI;
import java.util.Objects;

/**
 * What somebody sees who signed in but is in no namespace of this address:
 * this installation has nothing for them yet, and somebody has to invite them.
 *
 * <p>A page, not a redirect to the login, which would loop: it says what
 * happened and offers signing out as somebody else (the cookie tells the entry
 * point to go straight to the provider). It wears the host's branding, so
 * somebody turned away from a branded host does not suddenly see another name.
 *
 * <p>Somebody who works in namespaces of other addresses, but in none this one
 * serves, is offered a namespace of their own here ({@link PersonalNamespace}):
 * it is created when they click, never by arriving.
 */
@Controller
public class NoAccessController {

    private static final String HTML = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8";

    /** Where the page's offer posts to. */
    static final String PERSONAL = NamespaceOnboardingFilter.NO_ACCESS + "/personal";
    /** Where the offer goes in the page; replaced by nothing when there is no offer. */
    private static final String OFFER_MARK = "<!--personal-offer-->";

    private final BrandingProperties branding;
    private final BrandingShellController brandingShellController;
    private final PersonalNamespace personal;
    private final UserService userService;

    public NoAccessController(BrandingProperties branding, BrandingShellController brandingShellController,
                              PersonalNamespace personal, UserService userService) {
        this.branding = Objects.requireNonNull(branding, "branding");
        this.brandingShellController = Objects.requireNonNull(brandingShellController, "brandingShellController");
        this.personal = Objects.requireNonNull(personal, "personal");
        this.userService = Objects.requireNonNull(userService, "userService");
    }

    @GetMapping(value = NamespaceOnboardingFilter.NO_ACCESS, produces = HTML)
    @ResponseBody
    public ResponseEntity<String> noAccess(@CurrentUser UserId me, HttpServletRequest request,
                                           HttpServletResponse response) {
        Branding brand = branding.resolve(request.getServerName());
        response.addCookie(relogin(request));
        String page = brandingShellController.render("static/no-access.html", brand, "No access \u2014 " + brand.title());
        String offer = me == null ? "" : personal.offer(me, brandNamespace(brand)).map(id -> offer(id, request)).orElse("");
        return ResponseEntity.status(403).header("Content-Type", HTML).body(page.replace(OFFER_MARK, offer));
    }

    /**
     * Creates the namespace of their own the page offered and goes to the start page, where onboarding
     * runs again and lets them in. Without an offer (any more) the start page sends them back here.
     */
    @PostMapping(PERSONAL)
    public ResponseEntity<Void> createPersonal(@CurrentUser UserId me, HttpServletRequest request) {
        Namespace brand = brandNamespace(branding.resolve(request.getServerName()));
        personal.create(me, brand).ifPresent(created -> userService.selectNamespace(me, created.id()));
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(request.getContextPath() + "/")).build();
    }

    private static Namespace brandNamespace(Branding brand) {
        return brand.hasNamespace() ? new Namespace(brand.namespace()) : null;
    }

    /** The offer as a form; the id is a namespace id, which holds nothing HTML would read as markup. */
    private static String offer(String id, HttpServletRequest request) {
        String csrf = request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token
                ? "<input type=\"hidden\" name=\"" + token.getParameterName() + "\" value=\"" + token.getToken() + "\">"
                : "";
        return "<div id=\"personal-offer\" class=\"offer\">"
                + "<p>You work in namespaces of this installation, just in none this address serves. "
                + "You can create a namespace of your own here — <code>" + id + "</code>, empty, with you as its admin.</p>"
                + "<form method=\"post\" action=\"" + request.getContextPath() + PERSONAL + "\">" + csrf
                + "<button class=\"btn\" type=\"submit\">Create a namespace of your own</button></form></div>";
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
