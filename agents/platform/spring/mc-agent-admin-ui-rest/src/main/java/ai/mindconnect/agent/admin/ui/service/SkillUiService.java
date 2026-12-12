package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.page.SkillDetailPage;
import ai.mindconnect.agent.admin.ui.page.SkillFormPage;
import ai.mindconnect.agent.admin.ui.page.SkillListPage;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.SkillService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * The skills screens, over {@link SkillService}. Ids are their plain values.
 *
 * <p>A project's skills belong to a session's working directory and show up
 * in the chat that works there, not on this screen.
 *
 * <p>Only stored skills are writable here. A file is edited where it lies,
 * and this UI has no business writing into somebody's repository or home
 * directory — so a file-borne skill has a detail view and no buttons.
 */
@UiEndpoint(name = "Skill", value = SkillUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class SkillUiService {

    public static final String API = "/admin/api/skills";

    private static final String NAME_TAKEN = "NAME_TAKEN";
    private static final String INVALID = "INVALID";

    private final SkillService skillService;
    /** The form's "Access" field: who may use the skill. */
    private final DefinitionAccess access;

    public SkillUiService(SkillService skillService, DefinitionAccess access) {
        this.skillService = skillService;
        this.access = access;
    }

    /** Switched-off and file-shadowed stored skills included: this is where they are switched back on or deleted. */
    @UiGet
    public UiPage list(@UiValue UserId user) {
        return new SkillListPage(skillService.getSkills(user)).render();
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> raw, @UiValue UserId user) {
        String q = new FormBody(raw).str("q");
        return new SkillListPage(filter(skillService.getSkills(user), q), q).render();
    }

    @UiGet("/new")
    public UiPage newForm() {
        return withAccess(new SkillFormPage(null).render(), null);
    }

    /** The page with the form's "Access" field for those who may manage the namespace. */
    private UiPage withAccess(UiPage page, Skill skill) {
        access.addTo(page, skill == null ? null : AccessResource.Skill.of(skill.name()));
        return page;
    }

    /** @throws DomainException NOT_FOUND for no such skill */
    @UiGet("/{id}")
    public UiPage detail(String id, @UiValue UserId user) {
        return new SkillDetailPage(skillService.getSkill(SkillId.of(id), user)).render();
    }

    /** @throws DomainException NOT_FOUND for no such stored skill: a file has no form here */
    @UiGet("/{id}/edit")
    public UiPage editForm(String id, @UiValue UserId user) {
        Skill skill = skillService.getSkill(SkillId.of(id), user);
        if (skill.source() != SkillSource.MANAGED) throw DomainException.notFound("Skill", id);
        return withAccess(new SkillFormPage(skill).render(), skill);
    }

    /**
     * Put under a project's {@code .mindconnect/skills/}, a {@code SKILL.md} travels with the code.
     *
     * @throws DomainException NOT_FOUND for no such skill
     */
    @UiGet("/{id}/markdown")
    public UiResponse markdown(String id, @UiValue UserId user) {
        return UiResponse.text(skillService.getSkill(SkillId.of(id), user).toMarkdown(), "text/markdown");
    }

    /** The detail screen of the new skill, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @UiPost
    public UiResponse create(Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        Skill saved;
        try {
            saved = skillService.create(edited(body).apply(SkillService.draft()));
        } catch (DomainException e) {
            return UiResponse.patch(refusal(e, body.str("name")));
        }
        access.save(AccessResource.Skill.of(saved.name()), body);
        return UiResponse.page(detail(saved.id().value(), user));
    }

    /**
     * The detail screen of the skill, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form — also
     * when the skill was saved since the form was opened.
     *
     * @throws DomainException NOT_FOUND for no such skill
     */
    @UiPut("/{id}")
    public UiResponse update(String id, Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        Skill existing = skillService.getSkill(SkillId.of(id), user);
        Skill updated;
        try {
            updated = skillService.update(existing.id(), VersionedForms.version(body), edited(body), user);
        } catch (StaleVersionException e) {
            return UiResponse.patch(VersionedForms.changedMeanwhile("Skill '" + existing.name() + "'"));
        } catch (DomainException e) {
            return UiResponse.patch(refusal(e, body.str("name")));
        } catch (ConflictException e) {
            return UiResponse.patch(VersionedForms.refused("Skill", e.getMessage()));
        }
        // A rename took the grants along already; the form says who may use it now.
        access.save(AccessResource.Skill.of(updated.name()), body);
        return UiResponse.page(detail(id, user));
    }

    /**
     * The list without the skill, a {@link UiPage}; a file is not deleted here, which the screen says.
     *
     * @throws DomainException NOT_FOUND for no such skill
     */
    @UiDelete("/{id}")
    public UiResponse delete(String id, @UiValue UserId user) {
        try {
            skillService.delete(SkillId.of(id), user);
        } catch (ConflictException e) {
            return UiResponse.failed(e.getMessage());
        }
        return UiResponse.page(list(user));
    }

    /**
     * A refused save as the form's message: a name taken as on the agent form, under the name as a skill keeps
     * it, trimmed and in lower case; anything invalid as the store says it.
     */
    private static UiPatch refusal(DomainException refused, String name) {
        if (NAME_TAKEN.equals(refused.code())) {
            return VersionedForms.nameTaken("Skill", name == null ? null : name.strip().toLowerCase(Locale.ROOT));
        }
        if (INVALID.equals(refused.code())) return VersionedForms.refused("Skill", refused.getMessage());
        throw refused;
    }

    /** The comma-separated tools field as a list; empty when it says nothing. */
    /** The skill as the form has it: a field the form does not send keeps its value; the tools are the form's. */
    private static UnaryOperator<Skill> edited(FormBody body) {
        String name = body.str("name");
        String description = body.str("description");
        String group = body.str("group");
        String instructions = body.str("instructions");
        Boolean enabled = body.bool("enabled");
        List<String> tools = toolList(body.str("tools"));
        return skill -> skill.withGroup(group != null ? group : skill.group()).withFields(
                name != null ? name : skill.name(),
                description != null ? description : skill.description(),
                instructions != null ? instructions : skill.instructions(),
                tools, enabled != null ? enabled : skill.enabled());
    }

    private static List<String> toolList(String value) {
        if (value == null || value.isBlank()) return List.of();
        return Arrays.stream(value.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static List<Skill> filter(List<Skill> all, String q) {
        if (q == null || q.isBlank()) return all;
        String needle = q.toLowerCase();
        return all.stream()
                .filter(skill -> skill.name().contains(needle)
                        || skill.description().toLowerCase().contains(needle))
                .toList();
    }
}
