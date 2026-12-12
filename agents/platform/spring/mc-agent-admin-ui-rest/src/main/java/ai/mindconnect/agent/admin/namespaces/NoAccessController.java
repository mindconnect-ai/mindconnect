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
 * Admin UI namespaces: the page for somebody signed in but in no namespace of this address, with
 * sign-out and the offer of a namespace of their own.
 */
@Controller
public class NoAccessController {

    private static final String HTML = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8";

    static final String PERSONAL_NAMESPACE_OFFER_POST = NamespaceOnboardingFilter.NO_ACCESS + "/personal";
    private static final String PERSONAL_OFFER_PLACEHOLDER = "<!--personal-offer-->";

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
        response.addCookie(sendToProviderOnNextLoginCookie(request));
        String page = brandingShellController.render("static/no-access.html", brand, "No access \u2014 " + brand.title());
        String offer = me == null ? "" : personal.offer(me, brandNamespace(brand)).map(id -> personalNamespaceOfferForm(id, request)).orElse("");
        return ResponseEntity.status(403).header("Content-Type", HTML).body(page.replace(PERSONAL_OFFER_PLACEHOLDER, offer));
    }

    @PostMapping(PERSONAL_NAMESPACE_OFFER_POST)
    public ResponseEntity<Void> createPersonal(@CurrentUser UserId me, HttpServletRequest request) {
        Namespace brand = brandNamespace(branding.resolve(request.getServerName()));
        personal.create(me, brand).ifPresent(created -> userService.selectNamespace(me, created.id()));
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(request.getContextPath() + "/")).build();
    }

    private static Namespace brandNamespace(Branding brand) {
        return brand.hasNamespace() ? new Namespace(brand.namespace()) : null;
    }

    private static String personalNamespaceOfferForm(String id, HttpServletRequest request) {
        String csrf = request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token
                ? "<input type=\"hidden\" name=\"" + token.getParameterName() + "\" value=\"" + token.getToken() + "\">"
                : "";
        return "<div id=\"personal-offer\" class=\"offer\">"
                + "<p>You work in namespaces of this installation, just in none this address serves. "
                + "You can create a namespace of your own here — <code>" + id + "</code>, empty, with you as its admin.</p>"
                + "<form method=\"post\" action=\"" + request.getContextPath() + PERSONAL_NAMESPACE_OFFER_POST + "\">" + csrf
                + "<button class=\"btn\" type=\"submit\">Create a namespace of your own</button></form></div>";
    }

    private static Cookie sendToProviderOnNextLoginCookie(HttpServletRequest request) {
        Cookie cookie = new Cookie(NamespaceOnboardingFilter.RELOGIN_COOKIE, "1");
        cookie.setPath(request.getContextPath().isEmpty() ? "/" : request.getContextPath());
        cookie.setHttpOnly(true);
        cookie.setSecure(request.isSecure());
        cookie.setMaxAge(600);
        cookie.setAttribute("SameSite", "Lax");
        return cookie;
    }
}
