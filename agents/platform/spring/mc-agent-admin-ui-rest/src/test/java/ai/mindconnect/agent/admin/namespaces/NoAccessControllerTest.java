package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.branding.BrandingShellController;
import ai.mindconnect.agent.admin.branding.BrandingVariant;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultUserService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The page somebody sees who is in no namespace here. It is the login page's
 * sibling — same shell, same branding — so the checks are the same two: it
 * says what happened, and it wears the host's name.
 */
class NoAccessControllerTest {

    private static MockHttpServletRequest from(String host) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", NamespaceOnboardingFilter.NO_ACCESS);
        request.setServerName(host);
        return request;
    }

    private final UserService users = new DefaultUserService(new InMemoryUserRepository());
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT, Clock.systemUTC(), List.of(), id -> Optional.empty(), "example.com",
            List.of(Email.of("chief@example.com")));

    private NoAccessController controller(BrandingProperties branding) {
        return new NoAccessController(branding, new BrandingShellController(branding, null),
                new PersonalNamespace(namespaces, users, user -> true), users);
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

    private static final UserId STRANGER = UserId.of("stranger");

    @Test
    void somebodyListedElsewhereIsOfferedANamespaceOfTheirOwn_createdOnlyByTheClick() {
        UserId david = UserId.of("david");
        namespaces.ensure("erni", "ERNI AI", List.of(namespaces.actor(david).email()), new Namespace("erni"));

        String page = controller(new BrandingProperties()).noAccess(david, from("app.example.com"),
                new MockHttpServletResponse()).getBody();

        assertThat(page).contains("Create a namespace of your own").contains("<code>david</code>")
                .contains("action=\"" + NoAccessController.PERSONAL_NAMESPACE_OFFER_POST + "\"");
        assertThat(namespaces.findNamespace(new Namespace("david"))).as("the page creates nothing").isEmpty();
        assertThat(controller(new BrandingProperties()).noAccess(STRANGER, from("app.example.com"),
                new MockHttpServletResponse()).getBody()).as("somebody in no namespace is offered nothing")
                .doesNotContain("Create a namespace of your own");

        MockHttpServletRequest click = new MockHttpServletRequest("POST", NoAccessController.PERSONAL_NAMESPACE_OFFER_POST);
        click.setServerName("app.example.com");
        ResponseEntity<Void> answer = controller(new BrandingProperties()).createPersonal(david, click);

        assertThat(answer.getStatusCode().value()).isEqualTo(303);
        assertThat(answer.getHeaders().getLocation()).hasToString("/");
        assertThat(namespaces.findNamespace(new Namespace("david"))).get()
                .satisfies(ns -> assertThat(ns.brand()).as("this address wears no brand").isNull());
        assertThat(users.activeNamespace(david)).contains(new Namespace("david"));
    }

    @Test
    void thePageSaysWhatHappenedAndOffersTheWayBack() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseEntity<String> answer = controller(new BrandingProperties()).noAccess(STRANGER, from("localhost"), response);

        assertThat(answer.getStatusCode().value()).as("not a page that pretends to be fine").isEqualTo(403);
        assertThat(answer.getBody())
                .contains("<title>No access \u2014 Mindconnect Agent Runtime</title>")
                .contains("Sorry \u2014 you are not registered here.")
                .contains("in no namespace")
                .contains("Ask an administrator to invite you")
                .contains("Sign in with another account")
                .contains("href=\"/admin/logout\"");
    }

    @Test
    void itLeavesTheNoteThatSendsTheNextRequestStraightToTheProvider() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller(new BrandingProperties()).noAccess(STRANGER, from("localhost"), response);

        assertThat(response.getCookie(NamespaceOnboardingFilter.RELOGIN_COOKIE)).isNotNull()
                .satisfies(note -> {
                    assertThat(note.getValue()).isEqualTo("1");
                    assertThat(note.getMaxAge()).as("long enough to read the page, not forever").isEqualTo(600);
                    assertThat(note.isHttpOnly()).isTrue();
                });
    }

    @Test
    void itWearsTheBrandOfTheHostItWasAskedUnder() {
        BrandingProperties branding = erni();

        String page = controller(branding).noAccess(STRANGER, from("erni.mindconnect.ai"), new MockHttpServletResponse())
                .getBody();

        assertThat(page).contains("<title>No access \u2014 ERNI AI</title>")
                .contains("<h1 id=\"brand-title\">ERNI AI</h1>")
                .contains("href=\"/branding/erni.css\"");
        assertThat(controller(branding).noAccess(STRANGER, from("app.example.com"), new MockHttpServletResponse()).getBody())
                .as("an unbranded host keeps the shipped name").contains("Mindconnect Agent Runtime");
    }

    @Test
    void aBrandNameWithMarkupInItCannotBreakOut() {
        BrandingProperties branding = new BrandingProperties();
        branding.setTitle("<script>alert(1)</script>");

        String page = controller(branding).noAccess(STRANGER, from("localhost"), new MockHttpServletResponse()).getBody();

        assertThat(page).doesNotContain("<script>alert(1)</script>")
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;");
    }
}
