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
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The skills screens. Ids are their plain values.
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

    /** Optional: a host that wires no store still gets the screen, reading whatever files there are. */
    private final Supplier<Optional<SkillRepository>> repository;
    private final UserSkillDirectory userSkillDirectory;
    /** The form's "Access" field: who may use the skill. */
    private final DefinitionAccess access;

    public SkillUiService(Supplier<Optional<SkillRepository>> repository, UserSkillDirectory userSkillDirectory,
                          DefinitionAccess access) {
        this.repository = repository;
        this.userSkillDirectory = userSkillDirectory;
        this.access = access;
    }

    /** The store, or one that holds nothing when this host wires none. */
    private SkillRepository repository() {
        return repository.get().orElseGet(SkillRepository::empty);
    }

    private boolean canStore() {
        return repository.get().isPresent();
    }

    @UiGet
    public UiPage list(@UiValue UserId user) {
        return new SkillListPage(visible(user)).render();
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> raw, @UiValue UserId user) {
        String q = new FormBody(raw).str("q");
        return new SkillListPage(filter(visible(user), q), q).render();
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
        return new SkillDetailPage(find(id, user)).render();
    }

    /** @throws DomainException NOT_FOUND for no such stored skill */
    @UiGet("/{id}/edit")
    public UiPage editForm(String id) {
        Skill skill = stored(id);
        return withAccess(new SkillFormPage(skill).render(), skill);
    }

    /**
     * Put under a project's {@code .mindconnect/skills/}, a {@code SKILL.md} travels with the code.
     *
     * @throws DomainException NOT_FOUND for no such skill
     */
    @UiGet("/{id}/markdown")
    public UiResponse markdown(String id, @UiValue UserId user) {
        return UiResponse.text(find(id, user).toMarkdown(), "text/markdown");
    }

    /** The detail screen of the new skill, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @UiPost
    public UiResponse create(Map<String, Object> raw, @UiValue UserId user) {
        if (!canStore()) return UiResponse.patch(VersionedForms.noStore());
        var body = new FormBody(raw);
        Skill skill = Skill.create(body.str("name"), body.str("group"), body.str("description"),
                body.str("instructions"), toolList(body.str("tools")));
        if (!body.bool("enabled", true)) {
            skill = skill.withFields(skill.name(), skill.description(), skill.instructions(),
                    skill.tools(), false);
        }
        Skill saved;
        try {
            saved = repository().save(skill);
        } catch (DomainException e) {
            return UiResponse.patch(refusal(e, skill.name()));
        }
        access.save(AccessResource.Skill.of(saved.name()), body);
        return UiResponse.page(detail(saved.id().value(), user));
    }

    /**
     * The detail screen of the skill, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form — also
     * when the skill was saved since the form was opened.
     *
     * @throws DomainException NOT_FOUND for no such stored skill
     */
    @UiPut("/{id}")
    public UiResponse update(String id, Map<String, Object> raw, @UiValue UserId user) {
        if (!canStore()) return UiResponse.patch(VersionedForms.noStore());
        var body = new FormBody(raw);
        Skill existing = stored(id);
        Skill updated = existing
                .withFields(body.str("name"), body.str("description"), body.str("instructions"),
                        toolList(body.str("tools")), body.bool("enabled", existing.enabled()))
                .withGroup(body.str("group"))
                .withVersion(VersionedForms.version(body));
        try {
            repository().save(updated);
        } catch (StaleVersionException e) {
            return UiResponse.patch(VersionedForms.changedMeanwhile("Skill '" + existing.name() + "'"));
        } catch (DomainException e) {
            return UiResponse.patch(refusal(e, updated.name()));
        }
        // A rename took the grants along already; the form says who may use it now.
        access.save(AccessResource.Skill.of(updated.name()), body);
        return UiResponse.page(detail(id, user));
    }

    /** @throws DomainException NOT_FOUND for no such stored skill */
    @UiDelete("/{id}")
    public UiPage delete(String id, @UiValue UserId user) {
        SkillId skillId = stored(id).id();
        repository().deleteById(skillId);
        return new SkillListPage(visible(user)).render();
    }

    private Skill stored(String idValue) {
        return repository().findById(SkillId.of(idValue))
                .orElseThrow(() -> DomainException.notFound("Skill", idValue));
    }

    /** Stored and looked up by id, or one of the files, which are keyed by name. */
    private Skill find(String idValue, UserId user) {
        return repository().findById(SkillId.of(idValue))
                .or(() -> visible(user).stream()
                        .filter(skill -> skill.id().value().equals(idValue))
                        .findFirst())
                .orElseThrow(() -> DomainException.notFound("Skill", idValue));
    }

    /** Switched-off and file-shadowed stored skills included: this is where they are switched back on or deleted. */
    private List<Skill> visible(UserId user) {
        List<Skill> skills = new ArrayList<>(repository().findAll());
        userSkillDirectory.skillResolver(user.value()).all()
                .forEach(file -> skills.add(Skill.of(file, null, SkillSource.USER)));
        return List.copyOf(skills);
    }

    /** A refused save as the form's message: a name taken as on the agent form, anything else as the store says it. */
    private static UiPatch refusal(DomainException refused, String name) {
        if (NAME_TAKEN.equals(refused.code())) return VersionedForms.nameTaken("Skill", name);
        if (INVALID.equals(refused.code())) return VersionedForms.invalid("Skill", refused.getMessage());
        throw refused;
    }

    /** The comma-separated tools field as a list; empty when it says nothing. */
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
