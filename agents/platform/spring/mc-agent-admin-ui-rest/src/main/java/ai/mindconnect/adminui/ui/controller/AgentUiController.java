package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.adminui.ui.component.AgentFormComponent;
import ai.mindconnect.adminui.ui.page.AgentFormPage;
import ai.mindconnect.adminui.ui.page.AgentListPage;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.chatui.service.SessionOwnership;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The agent screens. Ids in paths are their plain values.
 */
@RestController
@RequestMapping("/admin/api/agents")
public class AgentUiController {

    private final PluginRegistry registry;
    private final AgentManagement agentManagement;
    private final SessionManagement sessionManagement;
    private final SessionOwnership ownership;
    private final LlmConfigRepository llmConfigRepository;
    private final ObjectMapper objectMapper;
    /** Fills the form's skills picker; optional, like the skills screen's own store. */
    private final ObjectProvider<SkillRepository> skillCatalog;
    private final AgentForm form;
    private final AgentDetailView detail;

    public AgentUiController(PluginRegistry registry,
                             LlmConfigRepository llmConfigRepository,
                             ObjectMapper objectMapper,
                             ObjectProvider<SkillRepository> skillCatalog,
                             AgentDetailView detail) {
        this.registry = registry;
        this.agentManagement = registry.get(AgentManagement.class);
        this.sessionManagement = registry.get(SessionManagement.class);
        this.ownership = new SessionOwnership(registry);
        this.llmConfigRepository = llmConfigRepository;
        this.objectMapper = objectMapper;
        this.skillCatalog = skillCatalog;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
    }

    @GetMapping
    public UiPage list(@RequestParam(required = false) String q) {
        return new AgentListPage(filterAgents(agentManagement.getAgents(), q), q).render();
    }

    @PostMapping("/search")
    public UiPage search(@RequestBody Map<String, Object> raw) {
        return list(new FormBody(raw).str("q"));
    }

    private static List<ManagedAgent> filterAgents(List<ManagedAgent> all, String q) {
        if (q == null || q.isBlank()) return all;
        String needle = q.toLowerCase();
        return all.stream()
                .filter(a -> a.definition().name().toLowerCase().contains(needle)
                        || a.definition().description().toLowerCase().contains(needle))
                .toList();
    }

    @GetMapping("/new")
    public UiPage newForm() {
        return formPage(null).render();
    }

    /** The form of an agent, or of a new one for {@code null}, with every agent there is to pick from. */
    private AgentFormPage formPage(ManagedAgent agent) {
        return new AgentFormPage(agent, llmConfigRepository, defaultModel(), agentManagement.getAgents(), objectMapper,
                skills());
    }

    @GetMapping("/{id}")
    public ResponseEntity<UiPage> detail(@PathVariable("id") String idValue,
                                         @RequestParam(required = false) String section,
                                         @RequestParam(required = false) String row,
                                         @CurrentUser UserId user) {
        return detail.page(idValue, section, row, user);
    }

    @DeleteMapping("/{id}/sessions/{sessionId}")
    public ResponseEntity<UiPatch> deleteSession(@PathVariable("id") String idValue,
                                                 @PathVariable("sessionId") String sessionIdValue,
                                                 @CurrentUser UserId user) {
        var sessionId = SessionId.of(sessionIdValue);
        // The tab lists the caller's sessions only; someone else's is answered like a missing one.
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        // Through the management: what else is kept of the session goes with it.
        sessionManagement.delete(sessionId);
        return agentManagement.findAgentById(AgentId.of(idValue))
                .map(a -> ResponseEntity.ok(detail.of(a, user).refreshSessions()))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/edit")
    public ResponseEntity<UiPage> editForm(@PathVariable("id") String idValue) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .map(a -> ResponseEntity.ok(formPage(a).render()))
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> raw,
                                    @CurrentUser UserId user) {
        var body = new FormBody(raw);
        String name = body.str("name");
        if (name == null || name.isBlank()) {
            throw DomainException.invalid("An agent needs a name");
        }
        if (agentManagement.findAgentByName(name).isPresent()) {
            return ResponseEntity.ok(VersionedForms.nameTaken("Agent", name));
        }
        // The model chosen, else the installation's default config; with neither the form stays with a toast.
        String model = Optional.ofNullable(body.str("llmConfigName")).filter(chosen -> !chosen.isBlank())
                .orElseGet(this::defaultModel);
        if (model == null) {
            return ResponseEntity.ok(VersionedForms.noModel("Agent"));
        }
        ManagedAgent created;
        try {
            // Compared with the form of a new agent: what the user left as shown stays as it starts.
            created = agentManagement.create(form.agent(ManagedAgent.of(AgentDefinition.of(name, model)),
                    formComponent(null).render(), body));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        // Only now is there an id to write into the definition.
        agentManagement.update(created.id(), created.version(), java.util.function.UnaryOperator.identity());
        return detail(created.id().value(), null, null, user);
    }

    /** When the agent was saved since the form was opened, the form stays with a toast. */
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable("id") String idValue,
                                    @RequestBody Map<String, Object> raw,
                                    @CurrentUser UserId user) {
        AgentId id = AgentId.of(idValue);
        var body = new FormBody(raw);
        ManagedAgent existing = agentManagement.findAgentById(id).orElse(null);
        if (existing == null) {
            return ResponseEntity.notFound().build();
        }
        String model = body.str("llmConfigName");
        if (model != null && model.isBlank()) {
            return ResponseEntity.ok(VersionedForms.noModel("Agent"));
        }
        ManagedAgent changed;
        try {
            changed = form.agent(existing, formComponent(existing).render(), body);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        String name = changed.definition().name();
        if (agentManagement.findAgentByName(name).filter(other -> !other.id().equals(id)).isPresent()) {
            return ResponseEntity.ok(VersionedForms.nameTaken("Agent", name));
        }
        // A form without a version is one that checks nothing: it saves over what is stored now.
        Long opened = VersionedForms.version(body);
        try {
            agentManagement.update(id, opened == null ? existing.version() : opened, stored -> changed);
            return detail(idValue, null, null, user);
        } catch (StaleVersionException e) {
            return ResponseEntity.ok(VersionedForms.changedMeanwhile("Agent '" + existing.definition().name() + "'"));
        }
    }

    /** The names already ticked ride along in the form body, so switching away and back loses nothing. */
    @PostMapping("/skills-field")
    public UiPatch skillsField(@RequestParam(value = "id", required = false) String idValue,
                               @RequestBody Map<String, Object> raw) {
        var body = new FormBody(raw);
        ManagedAgent agent = idValue == null || idValue.isBlank() ? null
                : agentManagement.findAgentById(AgentId.of(idValue)).orElse(null);
        var picker = formComponent(agent);
        return UiPatch.of().patch(UiPatch.Operation.replace("skills",
                picker.skillsField(AgentFormComponent.skillsMode(body.str(AgentFormComponent.SKILLS_MODE)),
                        body.strList("skills"))));
    }

    /** The form of {@code agent} as the edit page shows it; {@code null} for a new one. */
    private AgentFormComponent formComponent(ManagedAgent agent) {
        return new AgentFormComponent(agent, llmConfigRepository, defaultModel(), agentManagement.getAgents(),
                objectMapper, skills());
    }

    /** The config a new agent starts on; {@code null} where the installation has none. */
    private String defaultModel() {
        return registry.find(DefaultModel.class).map(DefaultModel::configName).orElse(null);
    }

    private SkillRepository skills() {
        return skillCatalog.getIfAvailable();
    }

    @PostMapping("/{id}/copy")
    public ResponseEntity<UiPage> copy(@PathVariable("id") String idValue) {
        AgentId id = AgentId.of(idValue);
        if (agentManagement.findAgentById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        ManagedAgent copy = agentManagement.copy(id);
        // The copy is an agent of its own: its id in its definition, not the original's.
        return ResponseEntity.ok(formPage(agentManagement.update(copy.id(), copy.version(), java.util.function.UnaryOperator.identity()))
                .render());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<UiPage> delete(@PathVariable("id") String idValue) {
        AgentId id = AgentId.of(idValue);
        return agentManagement.findAgentById(id)
                .map(existing -> {
                    agentManagement.delete(id);
                    return ResponseEntity.ok(new AgentListPage(agentManagement.getAgents()).render());
                })
                .orElse(ResponseEntity.notFound().build());
    }
}
