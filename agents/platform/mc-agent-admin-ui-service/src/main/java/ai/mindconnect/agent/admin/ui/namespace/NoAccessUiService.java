package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.admin.ui.common.CsrfFormToken;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.namespace.PersonalNamespace;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.user.port.in.UserService;

import java.time.Duration;
import java.util.Objects;

/**
 * Namespaces: the page for somebody signed in but in no namespace of this address, with sign-out and
 * the offer of a namespace of their own.
 */
@UiEndpoint(name = "NoAccess", value = NoAccessUiService.PAGE, routes = "ai.mindconnect.agent.admin.ui.route")
public class NoAccessUiService {

    public static final String PAGE = "/no-access";
    public static final String PERSONAL = PAGE + "/personal";
    public static final String RELOGIN_COOKIE = "mc-relogin";

    static final Duration RELOGIN_NOTE_KEPT = Duration.ofMinutes(10);
    private static final String HTML = "text/html";
    private static final String PERSONAL_OFFER_PLACEHOLDER = "<!--personal-offer-->";

    private final BrandedDocuments documents;
    private final PersonalNamespace personal;
    private final UserService userService;

    public NoAccessUiService(BrandedDocuments documents, PersonalNamespace personal, UserService userService) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.personal = Objects.requireNonNull(personal, "personal");
        this.userService = Objects.requireNonNull(userService, "userService");
    }

    @UiGet
    public UiResponse page(@UiValue UserId me, @UiValue CsrfFormToken token, UiRequest request) {
        Branding brand = documents.brandOf(request.host());
        String offer = personal.offer(me, brandNamespace(brand)).map(id -> offerForm(id, token)).orElse("");
        return UiResponse.forbidden(documents.noAccess(request.host()).replace(PERSONAL_OFFER_PLACEHOLDER, offer), HTML)
                .withCookie(UiResponse.Cookie.of(RELOGIN_COOKIE, "1").withMaxAge(RELOGIN_NOTE_KEPT));
    }

    @UiPost("/personal")
    public UiResponse createPersonal(@UiValue UserId me, UiRequest request) {
        Namespace brand = brandNamespace(documents.brandOf(request.host()));
        personal.create(me, brand).ifPresent(created -> userService.selectNamespace(me, created.id()));
        return UiResponse.navigate("/");
    }

    private static Namespace brandNamespace(Branding brand) {
        return brand.hasNamespace() ? new Namespace(brand.namespace()) : null;
    }

    private static String offerForm(String id, CsrfFormToken token) {
        String csrf = token == null ? ""
                : "<input type=\"hidden\" name=\"" + token.field() + "\" value=\"" + token.value() + "\">";
        return "<div id=\"personal-offer\" class=\"offer\">"
                + "<p>You work in namespaces of this installation, just in none this address serves. "
                + "You can create a namespace of your own here — <code>" + id + "</code>, empty, with you as its admin.</p>"
                + "<form method=\"post\" action=\"" + PERSONAL + "\">" + csrf
                + "<button class=\"btn\" type=\"submit\">Create a namespace of your own</button></form></div>";
    }
}
