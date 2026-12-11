package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.SkillRoutes;
import ai.mindconnect.adminui.ui.service.DefinitionAccess;
import ai.mindconnect.adminui.ui.service.VersionedForms;
import ai.mindconnect.adminui.ui.page.SkillDetailPage;
import ai.mindconnect.adminui.ui.page.SkillFormPage;
import ai.mindconnect.adminui.ui.page.SkillListPage;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agentrest.service.SkillNameRule;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The skills screens. Ids in paths are their plain values.
 *
 * <p>A project's skills belong to a session's working directory and show up
 * in the chat that works there, not on this screen.
 *
 * <p>Only stored skills are writable here. A file is edited where it lies,
 * and this UI has no business writing into somebody's repository or home
 * directory — so a file-borne skill has a detail view and no buttons.
 */
@RestController
@RequestMapping(SkillRoutes.API)
public class SkillUiController {

    private final ObjectProvider<SkillRepository> repositoryProvider;
    private final UserSkillDirectory userSkillDirectory;
    /** The form's "Access" field: who may use the skill. */
    private final DefinitionAccess access;

    /** A host that wires no store still gets the screen, reading whatever files there are. */
    public SkillUiController(ObjectProvider<SkillRepository> repository, UserSkillDirectory userSkillDirectory,
                             DefinitionAccess access) {
        this.repositoryProvider = repository;
        this.userSkillDirectory = userSkillDirectory;
        this.access = access;
    }

    /** The store, or one that holds nothing when this host wires none. */
    private SkillRepository repository() {
        SkillRepository stored = repositoryProvider.getIfAvailable();
        return stored == null ? SkillRepository.empty() : stored;
    }

    private boolean canStore() {
        return repositoryProvider.getIfAvailable() != null;
    }

    @GetMapping
    public UiPage list(@CurrentUser UserId user) {
        return new SkillListPage(visible(user)).render();
    }

    @PostMapping(SkillRoutes.SEARCH)
    public UiPage search(@RequestBody Map<String, Object> raw,
                         @CurrentUser UserId user) {
        String q = new FormBody(raw).str("q");
        return new SkillListPage(filter(visible(user), q), q).render();
    }

    @GetMapping(SkillRoutes.NEW)
    public UiPage newForm() {
        return withAccess(new SkillFormPage(null).render(), null);
    }

    /** The page with the form's "Access" field for those who may manage the namespace. */
    private UiPage withAccess(UiPage page, Skill skill) {
        access.addTo(page, skill == null ? null : AccessResource.Skill.of(skill.name()));
        return page;
    }

    @GetMapping(SkillRoutes.SKILL)
    public ResponseEntity<UiPage> detail(@PathVariable("id") String idValue,
                                         @CurrentUser UserId user) {
        return find(idValue, user)
                .map(skill -> ResponseEntity.ok(new SkillDetailPage(skill).render()))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping(SkillRoutes.EDIT)
    public ResponseEntity<UiPage> editForm(@PathVariable("id") String idValue) {
        return repository().findById(SkillId.of(idValue))
                .map(skill -> ResponseEntity.ok(withAccess(new SkillFormPage(skill).render(), skill)))
                .orElse(ResponseEntity.notFound().build());
    }

    /** Put under a project's {@code .mindconnect/skills/}, a {@code SKILL.md} travels with the code. */
    @GetMapping(value = SkillRoutes.MARKDOWN, produces = "text/markdown")
    public ResponseEntity<String> markdown(@PathVariable("id") String idValue,
                                           @CurrentUser UserId user) {
        return find(idValue, user)
                .map(skill -> ResponseEntity.ok(skill.toMarkdown()))
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> raw,
                                    @CurrentUser UserId user) {
        if (!canStore()) return ResponseEntity.ok(VersionedForms.noStore());
        var body = new FormBody(raw);
        Skill skill = Skill.create(body.str("name"), body.str("group"), body.str("description"),
                body.str("instructions"), toolList(body.str("tools")));
        if (!body.bool("enabled", true)) {
            skill = skill.withFields(skill.name(), skill.description(), skill.instructions(),
                    skill.tools(), false);
        }
        var refused = refusal(skill);
        if (refused != null) return ResponseEntity.ok(refused);
        Skill saved = repository().save(skill);
        access.save(AccessResource.Skill.of(saved.name()), body);
        return detail(saved.id().value(), user);
    }

    /** When the skill was saved since the form was opened, the form stays with a toast. */
    @PutMapping(SkillRoutes.SKILL)
    public ResponseEntity<?> update(@PathVariable("id") String idValue,
                                    @RequestBody Map<String, Object> raw,
                                    @CurrentUser UserId user) {
        if (!canStore()) return ResponseEntity.ok(VersionedForms.noStore());
        var body = new FormBody(raw);
        Skill existing = repository().findById(SkillId.of(idValue)).orElse(null);
        if (existing == null) return ResponseEntity.notFound().build();
        Skill updated = existing
                .withFields(body.str("name"), body.str("description"), body.str("instructions"),
                        toolList(body.str("tools")), body.bool("enabled", existing.enabled()))
                .withGroup(body.str("group"))
                .withVersion(VersionedForms.version(body));
        var refused = refusal(updated);
        if (refused != null) return ResponseEntity.ok(refused);
        try {
            repository().save(updated);
        } catch (StaleVersionException e) {
            return ResponseEntity.ok(VersionedForms.changedMeanwhile("Skill '" + existing.name() + "'"));
        }
        // A rename took the grants along already; the form says who may use it now.
        access.save(AccessResource.Skill.of(updated.name()), body);
        return detail(idValue, user);
    }

    @DeleteMapping(SkillRoutes.SKILL)
    public ResponseEntity<UiPage> delete(@PathVariable("id") String idValue,
                                         @CurrentUser UserId user) {
        SkillId id = SkillId.of(idValue);
        if (repository().findById(id).isEmpty()) return ResponseEntity.notFound().build();
        repository().deleteById(id);
        return ResponseEntity.ok(new SkillListPage(visible(user)).render());
    }

    /** Stored and looked up by id, or one of the files, which are keyed by name. */
    private Optional<Skill> find(String idValue, UserId user) {
        return repository().findById(SkillId.of(idValue))
                .or(() -> visible(user).stream()
                        .filter(skill -> skill.id().value().equals(idValue))
                        .findFirst());
    }

    /** Switched-off and file-shadowed stored skills included: this is where they are switched back on or deleted. */
    private List<Skill> visible(UserId user) {
        List<Skill> skills = new java.util.ArrayList<>(repository().findAll());
        userSkillDirectory.skillResolver(user.value()).all()
                .forEach(file -> skills.add(Skill.of(file, null, SkillSource.USER)));
        return List.copyOf(skills);
    }

    /** {@link SkillNameRule} as the form's message, or {@code null} when the skill can be saved. */
    private UiPatch refusal(Skill skill) {
        return SkillNameRule.violation(skill, repository()).map(violation -> switch (violation) {
            case UNUSABLE -> VersionedForms.unusableName("Skill", skill.name());
            case TAKEN -> VersionedForms.nameTaken("Skill", skill.name());
        }).orElse(null);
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
