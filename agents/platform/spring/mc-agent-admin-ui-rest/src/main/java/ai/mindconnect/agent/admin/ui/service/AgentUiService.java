package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.component.AgentFormComponent;
import ai.mindconnect.agent.admin.ui.page.AgentFormPage;
import ai.mindconnect.agent.admin.ui.page.AgentListPage;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The agent screens: the list, the form, the detail screen and what they save. Ids are their plain values.
 */
@UiEndpoint(name = "Agent", value = "/admin/api/agents", routes = "ai.mindconnect.agent.admin.ui.route")
public class AgentUiService {

    /** The kind of definition the form's "Access" field is about. */
    private static final String AGENTS = "agents";
    private static final String NAME_TAKEN = "NAME_TAKEN";

    /** Where the installation's default model is asked for. */
    private final PluginRegistry registry;
    private final AgentService agentService;
    private final LlmConfigService llmConfigService;
    private final ObjectMapper objectMapper;
    /** Fills the form's skills picker; optional, like the skills screen's own store, and asked at each use. */
    private final Supplier<Optional<SkillRepository>> skillRepository;
    private final AgentForm form;
    private final AgentDetailView detail;
    /** The form's "Access" field: who may use the agent. */
    private final DefinitionAccess access;

    public AgentUiService(PluginRegistry registry,
                          AgentService agentService,
                          LlmConfigService llmConfigService,
                          ObjectMapper objectMapper,
                          Supplier<Optional<SkillRepository>> skillRepository,
                          AgentDetailView detail,
                          DefinitionAccess access) {
        this.registry = registry;
        this.agentService = agentService;
        this.llmConfigService = llmConfigService;
        this.objectMapper = objectMapper;
        this.skillRepository = skillRepository;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
        this.access = access;
    }

    @UiGet
    public UiPage list(@UiQuery String q) {
        return new AgentListPage(filterAgents(agentService.getAgents(), q), q).render();
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> raw) {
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

    @UiGet("/new")
    public UiPage newForm() {
        return withAccess(formPage(null).render(), null);
    }

    /** The page with the form's "Access" field for those who may manage the namespace. */
    private UiPage withAccess(UiPage page, ManagedAgent agent) {
        access.addTo(page, AGENTS, agent == null ? null : agent.definition().name());
        return page;
    }

    /** The form of an agent, or of a new one for {@code null}, with every agent there is to pick from. */
    private AgentFormPage formPage(ManagedAgent agent) {
        return new AgentFormPage(agent, llmConfigService, defaultModel(), agentService.getAgents(), objectMapper,
                skills());
    }

    /** @throws DomainException NOT_FOUND for no such agent */
    @UiGet("/{id}")
    public UiPage detail(String id, @UiQuery String section, @UiQuery String row, @UiValue UserId user) {
        return detail.page(id, section, row, user);
    }

    /** @throws DomainException NOT_FOUND for someone else's session, or no such agent */
    @UiDelete("/{id}/sessions/{sessionId}")
    public UiPatch deleteSession(String id, String sessionId, @UiValue UserId user) {
        return detail.deleteSession(id, sessionId, user);
    }

    /** @throws DomainException NOT_FOUND for no such agent */
    @UiGet("/{id}/edit")
    public UiPage editForm(String id) {
        ManagedAgent agent = find(id);
        return withAccess(formPage(agent).render(), agent);
    }

    /**
     * Saves a new agent and answers with its detail screen, a {@link UiPage}; a name taken or no model to run
     * on keeps the form with a toast, a {@link UiPatch}.
     *
     * @throws DomainException INVALID for a form value of the wrong shape
     */
    @UiPost
    public UiResponse create(Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        String name = body.str("name");
        if (name == null || name.isBlank()) {
            throw DomainException.invalid("An agent needs a name");
        }
        // The model chosen, else the installation's default config; with neither the form stays with a toast.
        String model = body.str("llmConfigName");
        if ((model == null || model.isBlank()) && defaultModel() == null) {
            return UiResponse.patch(VersionedForms.noModel("Agent"));
        }
        ManagedAgent created;
        try {
            // Compared with the form of a new agent: what the user left as shown stays as it starts.
            ManagedAgent fresh = ManagedAgent.of(AgentDefinition.of(name,
                    model == null || model.isBlank() ? defaultModel() : model));
            created = agentService.create(apply(edit(formComponent(null).render(), body), fresh));
        } catch (DomainException e) {
            if (NAME_TAKEN.equals(e.code())) return UiResponse.patch(VersionedForms.nameTaken("Agent", name));
            throw e;
        }
        // Under the name it was stored under, which may differ from what the form typed.
        access.save(AGENTS, created.definition().name(), body);
        return UiResponse.page(detail(created.id().value(), null, null, user));
    }

    /**
     * Saves the agent and answers with its detail screen, a {@link UiPage}. When the agent was saved since the
     * form was opened, or the form names no model or a name taken, the form stays with a toast, a {@link UiPatch}.
     *
     * @throws DomainException NOT_FOUND for no such agent
     * @throws DomainException INVALID for a form value of the wrong shape
     */
    @UiPut("/{id}")
    public UiResponse update(String id, Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        ManagedAgent existing = find(id);
        String model = body.str("llmConfigName");
        if (model != null && model.isBlank()) {
            return UiResponse.patch(VersionedForms.noModel("Agent"));
        }
        UnaryOperator<ManagedAgent> change = edit(formComponent(existing).render(), body);
        try {
            // A form without a version is one that checks nothing: it saves over what is stored now.
            ManagedAgent saved = agentService.update(existing.id(), VersionedForms.version(body), change);
            // A rename took the grants along already; the form says who may use it now.
            access.save(AGENTS, saved.definition().name(), body);
            return UiResponse.page(detail(id, null, null, user));
        } catch (StaleVersionException e) {
            return UiResponse.patch(VersionedForms.changedMeanwhile("Agent '" + existing.definition().name() + "'"));
        } catch (DomainException e) {
            if (NAME_TAKEN.equals(e.code())) return UiResponse.patch(VersionedForms.nameTaken("Agent", body.str("name")));
            throw e;
        }
    }

    /** What the user changed in the form {@code shown}. */
    private UnaryOperator<ManagedAgent> edit(UiNode shown, FormBody body) {
        try {
            return form.edit(shown, body);
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }

    /** {@code agent} as {@code change} makes it; a value the runtime refuses is INVALID, as the service says it. */
    private static ManagedAgent apply(UnaryOperator<ManagedAgent> change, ManagedAgent agent) {
        try {
            return change.apply(agent);
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }

    /** The names already ticked ride along in the form body, so switching away and back loses nothing. */
    @UiPost("/skills-field")
    public UiPatch skillsField(@UiQuery("id") String idValue, Map<String, Object> raw) {
        var body = new FormBody(raw);
        ManagedAgent agent = idValue == null || idValue.isBlank() ? null
                : agentService.getAgents().stream()
                        .filter(each -> each.id().value().equals(idValue)).findFirst().orElse(null);
        var picker = formComponent(agent);
        return UiPatch.of().patch(UiPatch.Operation.replace("skills",
                picker.skillsField(AgentFormComponent.skillsMode(body.str(AgentFormComponent.SKILLS_MODE)),
                        body.strList("skills"))));
    }

    /** @throws DomainException NOT_FOUND for no such agent */
    @UiPost("/{id}/copy")
    public UiPage copy(String id) {
        // The management writes the copy's own id into its definition.
        ManagedAgent copy = agentService.copy(AgentId.of(id));
        return withAccess(formPage(copy).render(), copy);
    }

    /** @throws DomainException NOT_FOUND for no such agent */
    @UiDelete("/{id}")
    public UiPage delete(String id) {
        agentService.delete(AgentId.of(id));
        return new AgentListPage(agentService.getAgents()).render();
    }

    private ManagedAgent find(String idValue) {
        return agentService.getAgent(AgentId.of(idValue));
    }

    /** The form of {@code agent} as the edit page shows it; {@code null} for a new one. */
    private AgentFormComponent formComponent(ManagedAgent agent) {
        return new AgentFormComponent(agent, llmConfigService, defaultModel(), agentService.getAgents(),
                objectMapper, skills());
    }

    /** The config a new agent starts on; {@code null} where the installation has none. */
    private String defaultModel() {
        return registry.find(DefaultModel.class).map(DefaultModel::configName).orElse(null);
    }

    private SkillRepository skills() {
        return skillRepository.get().orElse(null);
    }
}
