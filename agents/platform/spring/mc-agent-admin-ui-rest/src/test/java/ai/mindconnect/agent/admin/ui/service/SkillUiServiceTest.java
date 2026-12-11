package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The skills screen manages the store, so it lists every stored skill —
 * including one switched off, which an agent can no longer load but which
 * still has to be found here to be switched back on — and it refuses a name
 * another stored skill already carries.
 */
class SkillUiServiceTest {

    private static final ai.mindconnect.agent.UserId ALICE = ai.mindconnect.agent.UserId.of("alice");

    private final InMemorySkillRepository repository = new InMemorySkillRepository(ScopeSupplier.local());
    private final SkillUiService service = service(repository);

    private static SkillUiService service(SkillRepository repository) {
        return new SkillUiService(skillService(repository), TestAccess.none());
    }

    private static ai.mindconnect.agent.api.service.SkillService skillService(SkillRepository repository) {
        return new ai.mindconnect.agent.api.service.SkillService(checked(repository),
                () -> Optional.of(ai.mindconnect.agent.session.directory.UserSkillDirectory.of("off")));
    }

    /** The store as the registry hands it out, refusing a name the runtime could not work with. */
    private static SkillRepository checked(SkillRepository repository) {
        return new ai.mindconnect.agent.management.skill.service.AccessCheckedSkillRepository(repository,
                Optional::empty);
    }

    private static Skill stored(String name, boolean enabled) {
        Skill skill = Skill.create(name, "Use when " + name, "Do it.", List.of());
        return enabled ? skill : skill.withFields(name, skill.description(), skill.instructions(), List.of(), false);
    }

    @Test
    void aSkillSwitchedOffStaysOnTheList() throws Exception {
        repository.save(stored("release", true));
        repository.save(stored("hotfix", false));

        String list = json(service.list(ALICE));

        assertThat(list).contains("release").contains("hotfix (off)");
    }

    @Test
    void aNameAnotherStoredSkillHasIsRefused_onCreateAndOnRename() throws Exception {
        repository.save(stored("release", true));
        Skill hotfix = repository.save(stored("hotfix", true));

        String created = json(service.create(Map.of("name", "Release", "description", "d",
                "instructions", "i"), ALICE));
        assertThat(created).contains("already a skill named 'release'");

        String renamed = json(service.update(hotfix.id().value(), Map.of("name", "release",
                "description", "d", "instructions", "i"), ALICE));
        assertThat(renamed).contains("already a skill named 'release'");

        assertThat(repository.findAll()).extracting(Skill::name).containsExactly("hotfix", "release");
    }

    @Test
    void aNameNoModelCouldTypeIsRefused() throws Exception {
        String created = json(service.create(Map.of("name", "weekly report", "description", "d",
                "instructions", "i"), ALICE));

        assertThat(created).contains("'weekly report' cannot be used as a name here");
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void aManagerCreatesASkillForAGroup_andItsFormShowsTheSelection() throws Exception {
        var namespaces = new ai.mindconnect.namespace.service.DefaultNamespaceService(
                new ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository(),
                ai.mindconnect.agent.scope.Namespace.DEFAULT);
        var acme = new ai.mindconnect.agent.scope.Namespace("acme");
        namespaces.create("acme", null, ALICE);
        namespaces.changeAccess(acme, ns -> ns.withGroup("support", java.util.Set.of()));
        var managed = new SkillUiService(skillService(repository),
                TestAccess.definitionAccess(namespaces, () -> ai.mindconnect.agent.scope.Scope.of(acme, ALICE)));

        assertThat(json(managed.newForm())).contains("Everyone in the namespace").contains("group:support");
        managed.create(Map.of("name", "release", "description", "d", "instructions", "i",
                "access", "SELECTED", "accessWho", List.of("group:support")), ALICE);

        assertThat(namespaces.findNamespace(acme).orElseThrow().grants()).singleElement().satisfies(grant -> {
            assertThat(grant.kind()).isEqualTo(ai.mindconnect.namespace.domain.AccessGrant.Kind.SKILL);
            assertThat(grant.name()).isEqualTo("release");
            assertThat(grant.grantees()).containsExactly("group:support");
        });
        Skill release = repository.findAll().getFirst();
        assertThat(json(managed.editForm(release.id().value(), ALICE))).contains("\"value\":\"SELECTED\"");
    }

    @Test
    void aSkillThatIsNotThereIsNotFound() {
        assertThatThrownBy(() -> service.detail("nobody", ALICE)).isInstanceOf(ai.mindconnect.common.DomainException.class)
                .extracting("code").isEqualTo("NOT_FOUND");
        assertThatThrownBy(() -> service.markdown("nobody", ALICE)).isInstanceOf(ai.mindconnect.common.DomainException.class);
        assertThatThrownBy(() -> service.delete("nobody", ALICE)).isInstanceOf(ai.mindconnect.common.DomainException.class);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
