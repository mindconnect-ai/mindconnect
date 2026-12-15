package ai.mindconnect.agent.admin.namespace;

import ai.mindconnect.agent.admin.ui.rest.web.NamespaceOnboardingFilter;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.branding.BrandingVariant;
import ai.mindconnect.agent.admin.ui.common.CsrfFormToken;
import ai.mindconnect.agent.admin.ui.namespace.NoAccessBinding;
import ai.mindconnect.agent.admin.ui.namespace.NoAccessUiService;
import ai.mindconnect.agent.admin.ui.route.NoAccessRoutes;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultUserService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The page somebody sees who is in no namespace here. It is the login page's
 * sibling — same shell, same branding — so the checks are the same two: it
 * says what happened, and it wears the host's name.
 */
class NoAccessUiServiceTest {

    private static final UserId STRANGER = UserId.of("stranger");

    private final UserService users = new DefaultUserService(new InMemoryUserRepository());
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT, Clock.systemUTC(), List.of(), id -> Optional.empty(), "example.com",
            List.of(Email.of("chief@example.com")));

    private UiRouter router(BrandingProperties branding) {
        return new UiRouter().add(NoAccessBinding.bind(new NoAccessUiService(new BrandedDocuments(branding, null),
                new PersonalNamespace(namespaces, users, user -> true), users)));
    }

    private static UiResponse.WithHeaders open(UiRouter router, UserId me, String host) throws Exception {
        return (UiResponse.WithHeaders) router.dispatch(call(NoAccessRoutes.PAGE, me, host).build());
    }

    private static UiRequest.Builder call(UiRoute route, UserId me, String host) {
        return UiRequest.of(route).host(host).value(UserId.class, () -> me)
                .value(CsrfFormToken.class, () -> new CsrfFormToken("_csrf", "token-1"));
    }

    private static String page(UiResponse.WithHeaders answer) {
        return ((UiResponse.Forbidden) answer.response()).message();
    }

    private static BrandingProperties erni() {
        BrandingProperties branding = new BrandingProperties();
        BrandingVariant erni = new BrandingVariant();
        erni.setUrlPattern("erni.mindconnect.ai");
        erni.setTitle("ERNI AI");
        erni.setLogo("logo.svg");
        erni.setStylesheet("erni.css");
        LinkedHashMap<String, BrandingVariant> variants = new LinkedHashMap<>();
        variants.put("erni", erni);
        branding.setSwitch(variants);
        return branding;
    }

    @Test
    void somebodyListedElsewhereIsOfferedANamespaceOfTheirOwn_createdOnlyByTheClick() throws Exception {
        UserId david = UserId.of("david");
        namespaces.ensure("erni", "ERNI AI", List.of(namespaces.actor(david).email()), new Namespace("erni"));
        UiRouter router = router(new BrandingProperties());

        String page = page(open(router, david, "app.example.com"));

        assertThat(page).contains("Create a namespace of your own").contains("<code>david</code>")
                .contains("action=\"" + NoAccessUiService.PERSONAL + "\"")
                .contains("<input type=\"hidden\" name=\"_csrf\" value=\"token-1\">");
        assertThat(namespaces.findNamespace(new Namespace("david"))).as("the page creates nothing").isEmpty();
        assertThat(page(open(router, STRANGER, "app.example.com"))).as("somebody in no namespace is offered nothing")
                .doesNotContain("Create a namespace of your own");

        UiResponse answer = router.dispatch(call(NoAccessRoutes.CREATE_PERSONAL, david, "app.example.com").build());

        assertThat(answer).isEqualTo(UiResponse.navigate("/"));
        assertThat(namespaces.findNamespace(new Namespace("david"))).get()
                .satisfies(ns -> assertThat(ns.brand()).as("this address wears no brand").isNull());
        assertThat(users.activeNamespace(david)).contains(new Namespace("david"));
    }

    @Test
    void thePageSaysWhatHappenedAndOffersTheWayBack() throws Exception {
        var answer = open(router(new BrandingProperties()), STRANGER, "localhost");

        assertThat(answer.response()).as("not a page that pretends to be fine").isInstanceOf(UiResponse.Forbidden.class);
        assertThat(((UiResponse.Forbidden) answer.response()).contentType()).isEqualTo("text/html");
        assertThat(page(answer))
                .contains("<title>No access — Mindconnect Agent Runtime</title>")
                .contains("Sorry — you are not registered here.")
                .contains("in no namespace")
                .contains("Ask an administrator to invite you")
                .contains("Sign in with another account")
                .contains("href=\"/admin/logout\"");
    }

    @Test
    void itLeavesTheNoteThatSendsTheNextRequestStraightToTheProvider() throws Exception {
        var answer = open(router(new BrandingProperties()), STRANGER, "localhost");

        assertThat(answer.cookies()).singleElement().satisfies(note -> {
            assertThat(note.name()).isEqualTo(NamespaceOnboardingFilter.RELOGIN_COOKIE);
            assertThat(note.value()).isEqualTo("1");
            assertThat(note.maxAge()).as("long enough to read the page, not forever").isEqualTo(Duration.ofSeconds(600));
            assertThat(note.httpOnly()).isTrue();
            assertThat(note.sameSite()).isEqualTo("Lax");
            assertThat(note.path()).as("the whole application").isNull();
        });
    }

    @Test
    void itWearsTheBrandOfTheHostItWasAskedUnder() throws Exception {
        UiRouter router = router(erni());

        assertThat(page(open(router, STRANGER, "erni.mindconnect.ai")))
                .contains("<title>No access — ERNI AI</title>")
                .contains("<h1 id=\"brand-title\">ERNI AI</h1>")
                .contains("href=\"/branding/erni.css\"");
        assertThat(page(open(router, STRANGER, "app.example.com")))
                .as("an unbranded host keeps the shipped name").contains("Mindconnect Agent Runtime");
    }

    @Test
    void aBrandNameWithMarkupInItCannotBreakOut() throws Exception {
        BrandingProperties branding = new BrandingProperties();
        branding.setTitle("<script>alert(1)</script>");

        assertThat(page(open(router(branding), STRANGER, "localhost"))).doesNotContain("<script>alert(1)</script>")
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;");
    }
}
