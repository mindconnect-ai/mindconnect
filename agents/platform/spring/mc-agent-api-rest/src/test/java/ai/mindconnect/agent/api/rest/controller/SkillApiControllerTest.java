package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.common.DomainException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.service.AccessFollowingSkillRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A skill is looked up by name, so the API refuses a name no model could type
 * as the caller's mistake and a name another skill already has as a conflict —
 * instead of failing with 500, or storing a second skill nobody can reach.
 */
class SkillApiControllerTest {

    private final InMemorySkillRepository repository = new InMemorySkillRepository(ScopeSupplier.local());
    private final SkillApiController controller = new SkillApiController(
            new AccessFollowingSkillRepository(repository, java.util.Optional::empty));

    private static SkillApiController.SkillRequest request(String name) {
        return new SkillApiController.SkillRequest(name, "Use when releasing", "Tag, then push.",
                List.of(), null, null);
    }

    @Test
    void anUnusableNameIsABadRequest() {
        assertRefused(() -> controller.create(request("Weekly Report")), "INVALID");
        assertRefused(() -> controller.create(request(null)), "INVALID");
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void aNameAnotherSkillHasIsAConflict_onCreateAndOnRename() {
        controller.create(request("release"));
        assertRefused(() -> controller.create(request("Release")), "NAME_TAKEN");

        Skill other = controller.create(request("hotfix"));
        assertRefused(() -> controller.update(other.id().value(), request("release")), "NAME_TAKEN");
        assertThat(repository.findAll()).extracting(Skill::name).containsExactly("hotfix", "release");
    }

    private static void assertRefused(ThrowingCallable save, String code) {
        assertThatThrownBy(save).isInstanceOfSatisfying(DomainException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }

    @Test
    void savingASkillUnderItsOwnNameIsNoConflict() {
        Skill saved = controller.create(request("release"));

        var updated = controller.update(saved.id().value(), new SkillApiController.SkillRequest(
                null, "Use when cutting a release", null, null, null, null));

        assertThat(updated.description()).isEqualTo("Use when cutting a release");
    }

    @Test
    void aRefusalAnswersWithTheBodyOfEveryRefusal() throws Exception {
        controller.create(request("release"));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ApiErrorAdvice()).build();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/skills")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"release\",\"description\":\"d\",\"instructions\":\"i\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                        .value("NAME_TAKEN"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/skills/"
                        + ai.mindconnect.agent.EntityId.randomValue()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                        .value("NOT_FOUND"));
    }
}
