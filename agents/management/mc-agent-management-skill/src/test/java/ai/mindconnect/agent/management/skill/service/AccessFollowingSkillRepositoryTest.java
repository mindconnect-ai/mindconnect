package ai.mindconnect.agent.management.skill.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;

/** A skill renamed or deleted is told to the access guard, so that the grants on its name go with it. */
class AccessFollowingSkillRepositoryTest {

    private final List<String> told = new CopyOnWriteArrayList<>();
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return true;
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return true;
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
        }

        @Override
        public void renamed(AccessResource from, AccessResource to) {
            told.add("renamed " + ((AccessResource.Skill) from).name() + " to " + ((AccessResource.Skill) to).name());
        }

        @Override
        public void deleted(AccessResource what) {
            told.add("deleted " + ((AccessResource.Skill) what).name());
        }
    };
    private final SkillRepository skills = new AccessFollowingSkillRepository(
            new InMemorySkillRepository(ScopeSupplier.local()), () -> Optional.of(guard));

    @Test
    void a_new_skill_is_no_rename_a_changed_name_is_and_a_delete_is_told() {
        Skill saved = skills.save(Skill.create("summarize", "Summarizes.", "Summarize.", List.of()));
        Skill renamed = skills.save(saved.withFields("digest", saved.description(), saved.instructions(),
                saved.tools(), saved.enabled()));

        skills.deleteById(renamed.id());

        assertThat(told).containsExactly("renamed summarize to digest", "deleted digest");
        assertThat(skills.findAll()).isEmpty();
    }
}
