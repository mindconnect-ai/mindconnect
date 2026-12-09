package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.skill.domain.Skill;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The skills screen manages the store, so it lists every stored skill —
 * including one switched off, which an agent can no longer load but which
 * still has to be found here to be switched back on — and it refuses a name
 * another stored skill already carries.
 */
class SkillUiControllerTest {

    private static final ai.mindconnect.agent.UserId ALICE = ai.mindconnect.agent.UserId.of("alice");

    private final InMemorySkillRepository repository = new InMemorySkillRepository(ScopeSupplier.local());
    private final SkillUiController controller = controller(repository);

    private static SkillUiController controller(SkillRepository repository) {
        var beans = new StaticListableBeanFactory();
        beans.addBean("skillRepository", repository);
        return new SkillUiController(beans.getBeanProvider(SkillRepository.class),
                ai.mindconnect.agent.session.directory.UserSkillDirectory.of("off"));
    }

    private static Skill stored(String name, boolean enabled) {
        Skill skill = Skill.create(name, "Use when " + name, "Do it.", List.of());
        return enabled ? skill : skill.withFields(name, skill.description(), skill.instructions(), List.of(), false);
    }

    @Test
    void aSkillSwitchedOffStaysOnTheList() throws Exception {
        repository.save(stored("release", true));
        repository.save(stored("hotfix", false));

        String list = json(controller.list(ALICE));

        assertThat(list).contains("release").contains("hotfix (off)");
    }

    @Test
    void aNameAnotherStoredSkillHasIsRefused_onCreateAndOnRename() throws Exception {
        repository.save(stored("release", true));
        Skill hotfix = repository.save(stored("hotfix", true));

        String created = json(controller.create(Map.of("name", "Release", "description", "d",
                "instructions", "i"), ALICE).getBody());
        assertThat(created).contains("already a skill named 'release'");

        String renamed = json(controller.update(hotfix.id().value(), Map.of("name", "release",
                "description", "d", "instructions", "i"), ALICE).getBody());
        assertThat(renamed).contains("already a skill named 'release'");

        assertThat(repository.findAll()).extracting(Skill::name).containsExactly("hotfix", "release");
    }

    @Test
    void aNameNoModelCouldTypeIsRefused() throws Exception {
        String created = json(controller.create(Map.of("name", "weekly report", "description", "d",
                "instructions", "i"), ALICE).getBody());

        assertThat(created).contains("'weekly report' cannot be used as a name here");
        assertThat(repository.findAll()).isEmpty();
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
