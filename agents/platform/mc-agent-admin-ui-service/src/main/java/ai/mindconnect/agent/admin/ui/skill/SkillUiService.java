package ai.mindconnect.agent.admin.ui.skill;

import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.common.VersionedForm;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.SkillService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.ui.shared.FormBody;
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
 * Skills screen: the endpoints of the skill list, detail, form and Markdown export, writing only
 * stored skills.
 */
@UiEndpoint(name = "Skill", value = SkillUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class SkillUiService {

    public static final String API = "/admin/api/skills";

    private static final String NAME_TAKEN = "NAME_TAKEN";
    private static final String INVALID = "INVALID";

    private final SkillService skillService;
    private final DefinitionAccess skillAccessField;

    public SkillUiService(SkillService skillService, DefinitionAccess skillAccessField) {
        this.skillService = skillService;
        this.skillAccessField = skillAccessField;
    }

    @UiGet
    public UiPage list(@UiValue UserId user) {
        return new SkillListPage(skillService.getSkills(user), null).render();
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

    private UiPage withAccess(UiPage page, Skill skill) {
        skillAccessField.addTo(page, skill == null ? null : AccessResource.Skill.of(skill.name()));
        return page;
    }

    @UiGet("/{id}")
    public UiPage detail(String id, @UiValue UserId user) {
        return new SkillDetailPage(skillService.getSkill(SkillId.of(id), user)).render();
    }

    @UiGet("/{id}/edit")
    public UiPage editForm(String id, @UiValue UserId user) {
        Skill skill = skillService.getSkill(SkillId.of(id), user);
        if (skill.source() != SkillSource.MANAGED) throw DomainException.notFound("Skill", id);
        return withAccess(new SkillFormPage(skill).render(), skill);
    }

    @UiGet("/{id}/markdown")
    public UiResponse markdown(String id, @UiValue UserId user) {
        return UiResponse.text(skillService.getSkill(SkillId.of(id), user).toMarkdown(), "text/markdown");
    }

    @UiPost
    public UiResponse create(Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        Skill saved;
        try {
            saved = skillService.create(editedKeepingUnsentFields(body).apply(SkillService.draft()));
        } catch (DomainException e) {
            return UiResponse.patch(refusalAsFormMessage(e, body.str("name")));
        }
        skillAccessField.save(AccessResource.Skill.of(saved.name()), body);
        return UiResponse.page(detail(saved.id().value(), user));
    }

    @UiPut("/{id}")
    public UiResponse update(String id, Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        Skill existing = skillService.getSkill(SkillId.of(id), user);
        Skill updated;
        try {
            updated = skillService.update(existing.id(), VersionedForm.version(body), editedKeepingUnsentFields(body), user);
        } catch (StaleVersionException e) {
            return UiResponse.patch(VersionedForm.changedMeanwhile("Skill '" + existing.name() + "'"));
        } catch (DomainException e) {
            return UiResponse.patch(refusalAsFormMessage(e, body.str("name")));
        } catch (ConflictException e) {
            return UiResponse.patch(VersionedForm.refused("Skill", e.getMessage()));
        }
        skillAccessField.save(AccessResource.Skill.of(updated.name()), body);
        return UiResponse.page(detail(id, user));
    }

    @UiDelete("/{id}")
    public UiResponse delete(String id, @UiValue UserId user) {
        try {
            skillService.delete(SkillId.of(id), user);
        } catch (ConflictException e) {
            return UiResponse.failed(e.getMessage());
        }
        return UiResponse.page(list(user));
    }

    private static UiPatch refusalAsFormMessage(DomainException refused, String name) {
        if (NAME_TAKEN.equals(refused.code())) {
            return VersionedForm.nameTaken("Skill", name == null ? null : name.strip().toLowerCase(Locale.ROOT));
        }
        if (INVALID.equals(refused.code())) return VersionedForm.refused("Skill", refused.getMessage());
        throw refused;
    }

    private static UnaryOperator<Skill> editedKeepingUnsentFields(FormBody body) {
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
