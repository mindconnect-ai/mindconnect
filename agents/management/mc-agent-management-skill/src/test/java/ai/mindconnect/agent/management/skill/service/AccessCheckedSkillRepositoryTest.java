package ai.mindconnect.agent.management.skill.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;

/**
 * Saving and deleting a skill is managing it, a rename under both names; a skill renamed or deleted is told to
 * the follower, so that the grants on its name go with it.
 */
class AccessCheckedSkillRepositoryTest {

    private final List<String> told = new CopyOnWriteArrayList<>();
    private final AccessGrantFollower follower = new AccessGrantFollower() {
        @Override
        public void renamed(AccessResource from, AccessResource to) {
            told.add("renamed " + ((AccessResource.Skill) from).name() + " to " + ((AccessResource.Skill) to).name());
        }

        @Override
        public void deleted(AccessResource what) {
            told.add("deleted " + ((AccessResource.Skill) what).name());
        }
    };
    /** Whoever the work runs for may manage the skills named {@code mine-*} alone. */
    private final AccessGuard minesOnly = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return action != AccessAction.MANAGE || ((AccessResource.Skill) what).name().startsWith("mine-");
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return allows(action, what);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
            }
        }
    };
    private final SkillRepository stored = new InMemorySkillRepository(ScopeSupplier.local());

    @Test
    void a_new_skill_is_no_rename_a_changed_name_is_and_a_delete_is_told() {
        SkillRepository skills = new AccessCheckedSkillRepository(stored, Optional::empty, () -> Optional.of(follower));
        Skill saved = skills.save(Skill.create("summarize", "Summarizes.", "Summarize.", List.of()));
        Skill renamed = skills.save(saved.withFields("digest", saved.description(), saved.instructions(),
                saved.tools(), saved.enabled()));

        skills.deleteById(renamed.id());

        assertThat(told).containsExactly("renamed summarize to digest", "deleted digest");
        assertThat(skills.findAll()).isEmpty();
    }

    @Test
    void a_rename_needs_manage_on_the_stored_and_on_the_new_name() {
        Skill payroll = stored.save(Skill.create("payroll", "Pays.", "Pay.", List.of()));
        Skill mine = stored.save(Skill.create("mine-a", "Mine.", "Do.", List.of()));
        SkillRepository skills = new AccessCheckedSkillRepository(stored, () -> Optional.of(minesOnly),
                () -> Optional.of(follower));

        assertThatThrownBy(() -> skills.save(renamed(payroll, "mine-x"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> skills.save(renamed(mine, "payroll-2"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> skills.deleteById(payroll.id())).isInstanceOf(AccessDeniedException.class);
        assertThat(stored.findAll()).extracting(Skill::name).containsExactlyInAnyOrder("payroll", "mine-a");
        assertThat(told).isEmpty();

        Skill mineB = skills.save(renamed(mine, "mine-b"));
        skills.deleteById(mineB.id());
        assertThat(told).as("told only of what the guard let manage").containsExactly("renamed mine-a to mine-b",
                "deleted mine-b");
    }

    @Test
    void a_skill_one_may_not_read_is_not_there_to_list_find_change_or_delete() {
        Skill secret = stored.save(Skill.create("secret", "Hides.", "Hide.", List.of()));
        stored.save(Skill.create("open", "Shows.", "Show.", List.of()));
        AccessGuard secretHidden = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return !((AccessResource.Skill) what).name().equals("secret");
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return allows(action, what);
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                if (!allows(action, what)) {
                    throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
                }
            }
        };
        SkillRepository skills = new AccessCheckedSkillRepository(stored, () -> Optional.of(secretHidden),
                () -> Optional.of(follower));

        assertThat(skills.findAll()).extracting(Skill::name).containsExactly("open");
        assertThat(skills.findById(secret.id())).isEmpty();
        assertThat(skills.findByName("secret")).isEmpty();
        assertThatThrownBy(() -> skills.save(renamed(secret, "mine")))
                .isInstanceOf(NoSuchElementException.class).hasMessage("There is no skill " + secret.id().value());
        skills.deleteById(secret.id());
        assertThat(stored.findById(secret.id())).get().extracting(Skill::name).isEqualTo("secret");
        assertThat(told).isEmpty();
    }

    private static Skill renamed(Skill skill, String name) {
        return skill.withFields(name, skill.description(), skill.instructions(), skill.tools(), skill.enabled());
    }
}
