package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.admin.ui.page.ExtensionListPage;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.extension.adapter.memory.InMemoryBrandActivationRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryExtensionActivationRepository;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.service.DefaultExtensionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Extensions screen switches in the namespace at hand, and for the brand only
 * from the brand's own namespace: elsewhere the service refuses and the screen
 * says why.
 */
class ExtensionUiServiceTest {

    private static final ExtensionId ACME = ExtensionId.of("acme-crm");
    private static final UserId DAVID = UserId.of("david");

    private Namespace namespace = new Namespace("erni-zurich");
    private final DefaultExtensionService extensions = new DefaultExtensionService(new ExtensionRegistry(List.of(
            new Extension(new ExtensionManifest(ACME, "Acme", "1.0", null, null, null, null, true, null, null),
                    "acme.jar"))),
            new InMemoryExtensionActivationRepository(), new InMemoryBrandActivationRepository(),
            () -> Optional.of("erni"), () -> namespace, Set.of());
    private final ExtensionUiService service = new ExtensionUiService(extensions,
            manifests -> new ExtensionListPage.Classpath(ExtensionAudit.clean().unmanaged(), Map.of()),
            () -> List.of("Acme agent"));

    @Test
    void a_switch_in_the_namespace_takes_effect_and_names_what_was_installed() throws Exception {
        String page = json(service.disable(DAVID, ACME.value()));

        assertThat(page).contains("'Acme' is now off in this namespace. Installed here: Acme agent.", "Changed");
        assertThat(extensions.isEnabled(ACME)).isFalse();
    }

    @Test
    void outside_the_brand_s_own_namespace_the_brand_is_not_decided_for() throws Exception {
        String page = json(service.disableForBrand(DAVID, ACME.value()));

        assertThat(page).contains("Deciding for a brand is done from the brand's own namespace.", "Not changed");
        assertThat(extensions.find(ACME).orElseThrow().brandDecision()).isEmpty();
    }

    @Test
    void from_the_brand_s_own_namespace_it_is() throws Exception {
        namespace = new Namespace("erni");

        String page = json(service.disableForBrand(DAVID, ACME.value()));

        assertThat(page).contains("'Acme' is now off for the brand erni.");
        assertThat(extensions.find(ACME).orElseThrow().brandDecision()).isPresent();
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
