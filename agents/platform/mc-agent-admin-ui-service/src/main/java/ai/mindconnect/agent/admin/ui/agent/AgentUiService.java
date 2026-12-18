package ai.mindconnect.agent.admin.ui.agent;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.common.VersionedForm;
import ai.mindconnect.agent.management.agent.AgentEditingService;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Agent screens: the endpoints of the agent list, form and detail page and what they save or
 * delete.
 */
@UiEndpoint(name = "Agent", value = "/admin/agents", routes = "ai.mindconnect.agent.admin.ui.route")
public class AgentUiService {

    private static final String AGENTS = "agents";
    private static final String NAME_TAKEN = "NAME_TAKEN";

    private final AgentEditingService agentEditingService;
    private final LlmConfigService llmConfigService;
    private final ObjectMapper objectMapper;
    private final ManagementRuntime runtime;
    private final AgentFormReader form;
    private final AgentDetailLoader detail;
    private final DefinitionAccess access;

    public AgentUiService(AgentEditingService agentEditingService,
                          LlmConfigService llmConfigService,
                          ObjectMapper objectMapper,
                          ManagementRuntime runtime,
                          AgentDetailLoader detail,
                          DefinitionAccess access) {
        this.agentEditingService = agentEditingService;
        this.llmConfigService = llmConfigService;
        this.objectMapper = objectMapper;
        this.runtime = runtime;
        this.form = new AgentFormReader(objectMapper);
        this.detail = detail;
        this.access = access;
    }

    @UiGet
    public UiPage list(@UiQuery String q) {
        return new AgentListPage(filterAgents(agentEditingService.getAgents(), q), q).render();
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

    private UiPage withAccess(UiPage page, ManagedAgent agent) {
        access.addTo(page, AGENTS, agent == null ? null : agent.definition().name());
        return page;
    }

    private AgentFormPage formPage(ManagedAgent agent) {
        return new AgentFormPage(agent, llmConfigService, defaultModel(), agentEditingService.getAgents(), objectMapper,
                skills());
    }

    @UiGet("/{id}")
    public UiPage detail(String id, @UiQuery String section, @UiQuery String row, @UiValue UserId user) {
        return detail.page(id, section, row, user);
    }

    @UiDelete("/{id}/sessions/{sessionId}")
    public UiPatch deleteSession(String id, String sessionId, @UiValue UserId user) {
        return detail.deleteSession(id, sessionId, user);
    }

    @UiGet("/{id}/edit")
    public UiPage editForm(String id) {
        ManagedAgent agent = find(id);
        return withAccess(formPage(agent).render(), agent);
    }

    @UiPost
    public UiResponse create(Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        String name = body.str("name");
        if (name == null || name.isBlank()) {
            throw DomainException.invalid("An agent needs a name");
        }
        String model = body.str("llmConfigName");
        if ((model == null || model.isBlank()) && defaultModel() == null) {
            return UiResponse.patch(VersionedForm.noModel("Agent"));
        }
        ManagedAgent created;
        try {
            ManagedAgent fresh = ManagedAgent.of(AgentDefinition.of(name,
                    model == null || model.isBlank() ? defaultModel() : model));
            created = agentEditingService.create(apply(edit(formComponent(null).render(), body), fresh));
        } catch (DomainException e) {
            if (NAME_TAKEN.equals(e.code())) return UiResponse.patch(VersionedForm.nameTaken("Agent", name));
            throw e;
        }
        access.save(AGENTS, created.definition().name(), body);
        return UiResponse.page(detail(created.id().value(), null, null, user));
    }

    @UiPut("/{id}")
    public UiResponse update(String id, Map<String, Object> raw, @UiValue UserId user) {
        var body = new FormBody(raw);
        ManagedAgent existing = find(id);
        String model = body.str("llmConfigName");
        if (model != null && model.isBlank()) {
            return UiResponse.patch(VersionedForm.noModel("Agent"));
        }
        UnaryOperator<ManagedAgent> change = edit(formComponent(existing).render(), body);
        try {
            Long version = VersionedForm.version(body);
            ManagedAgent saved = version == null ? agentEditingService.update(existing.id(), change)
                    : agentEditingService.update(existing.id(), version, change);
            access.save(AGENTS, saved.definition().name(), body);
            return UiResponse.page(detail(id, null, null, user));
        } catch (StaleVersionException e) {
            return UiResponse.patch(VersionedForm.changedMeanwhile("Agent '" + existing.definition().name() + "'"));
        } catch (DomainException e) {
            if (NAME_TAKEN.equals(e.code())) return UiResponse.patch(VersionedForm.nameTaken("Agent", body.str("name")));
            throw e;
        }
    }

    private UnaryOperator<ManagedAgent> edit(UiNode shown, FormBody body) {
        try {
            return form.edit(shown, body);
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }

    private static ManagedAgent apply(UnaryOperator<ManagedAgent> change, ManagedAgent agent) {
        try {
            return change.apply(agent);
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
    }

    @UiPost("/skills-field")
    public UiPatch skillsField(@UiQuery("id") String idValue, Map<String, Object> raw) {
        var body = new FormBody(raw);
        ManagedAgent agent = idValue == null || idValue.isBlank() ? null
                : agentEditingService.getAgents().stream()
                        .filter(each -> each.id().value().equals(idValue)).findFirst().orElse(null);
        var picker = formComponent(agent);
        return UiPatch.of().patch(UiPatch.Operation.replace("skills",
                picker.skillsField(AgentFormComponent.skillsMode(body.str(AgentFormComponent.SKILLS_MODE)),
                        body.strList("skills"))));
    }

    @UiPost("/{id}/copy")
    public UiPage copy(String id) {
        ManagedAgent copy = agentEditingService.copy(AgentId.of(id));
        return withAccess(formPage(copy).render(), copy);
    }

    @UiDelete("/{id}")
    public UiPage delete(String id) {
        agentEditingService.delete(AgentId.of(id));
        return new AgentListPage(agentEditingService.getAgents(), null).render();
    }

    private ManagedAgent find(String idValue) {
        return agentEditingService.getAgent(AgentId.of(idValue));
    }

    private AgentFormComponent formComponent(ManagedAgent agent) {
        return new AgentFormComponent(agent, llmConfigService, defaultModel(), agentEditingService.getAgents(),
                objectMapper, skills());
    }

    private String defaultModel() {
        return agentEditingService.findDefaultModel().orElse(null);
    }

    private SkillRepository skills() {
        return skillRepository().orElse(null);
    }

    private Optional<SkillRepository> skillRepository() {
        return runtime.find(SkillRepository.class);
    }
}
