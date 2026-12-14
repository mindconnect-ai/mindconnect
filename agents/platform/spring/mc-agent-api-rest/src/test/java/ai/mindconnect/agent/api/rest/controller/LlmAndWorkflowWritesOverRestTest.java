package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.service.llm.LlmConfigTestService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.admin.api.WorkflowApiController;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import jakarta.servlet.Filter;

/**
 * Over JSON, on a host without the admin UI, LLM configs and workflow definitions are written as the
 * installation's access policy lets the caller: a plain user of the namespace gets 403 and nothing changes, the
 * namespace's admin writes, and the plain user still lists, reads and runs them. The controllers get the
 * services of a registry built without Spring, which the access checks are installed in.
 */
class LlmAndWorkflowWritesOverRestTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");

    @TempDir
    Path dir;

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final ObjectMapper json = new ObjectMapper().registerModule(new LlmJsonModule());
    private LlmConfigRepository storedConfigs;
    private WorkflowDataRepository storedWorkflows;
    private ManagementRuntime runtime;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir)
                .modelGateway(mock(ModelGateway.class))
                .plugin(new LlmConfigPlugin(), new WorkflowRepositoryPlugin()).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(BOB).email(), NamespaceRole.USER);
        storedConfigs = registry.get(LlmConfigRepository.class);
        storedWorkflows = registry.get(WorkflowDataRepository.class);
        // The system writes the workflow, as seeding does; the controllers get the registry's services.
        storedWorkflows.save("payroll", new WorkflowData());

        LlmConfigApiController configs = new LlmConfigApiController(new LlmConfigApiService(
                registry.get(LlmConfigService.class), mock(LlmConfigTestService.class)));
        WorkflowApiController workflows = new WorkflowApiController(new WorkflowAdminService(storedWorkflows,
                registry.get(WorkflowInstanceRepository.class), new JsonMapperFactory(List.of())),
                new JsonMapperFactory(List.of()));
        mvc = MockMvcBuilders.standaloneSetup(configs, workflows)
                .setControllerAdvice(new ApiErrorAdvice(), new AccessDeniedAdvice())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(json))
                .addFilters(scopeOfTheCaller()).build();
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void a_plain_user_may_not_create_an_llm_config_the_admin_may() throws Exception {
        caller.set(BOB);
        mvc.perform(post("/api/llm-configs").contentType(MediaType.APPLICATION_JSON).content(config("opus")))
                .andExpect(status().isForbidden());
        assertThat(storedConfigs.findAll()).isEmpty();

        caller.set(CAROL);
        mvc.perform(post("/api/llm-configs").contentType(MediaType.APPLICATION_JSON).content(config("opus")))
                .andExpect(status().isOk());
        assertThat(storedConfigs.findByName("opus")).isPresent();

        caller.set(BOB);
        mvc.perform(get("/api/llm-configs")).andExpect(status().isOk());
        mvc.perform(delete("/api/llm-configs/" + storedConfigs.findByName("opus").orElseThrow().id().value()))
                .andExpect(status().isForbidden());
        assertThat(storedConfigs.findByName("opus")).isPresent();
    }

    @Test
    void a_plain_user_may_not_change_a_workflow_definition_the_admin_may() throws Exception {
        caller.set(BOB);
        String stored = mvc.perform(get("/api/workflows/payroll")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(put("/api/workflows/payroll").contentType(MediaType.APPLICATION_JSON).content(stored))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/workflows/other").contentType(MediaType.APPLICATION_JSON).content(stored))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/workflows/payroll")).andExpect(status().isForbidden());
        assertThat(storedWorkflows.listIds()).containsExactly("payroll");

        caller.set(CAROL);
        mvc.perform(put("/api/workflows/payroll").contentType(MediaType.APPLICATION_JSON).content(stored))
                .andExpect(status().isOk());
        mvc.perform(put("/api/workflows/other").contentType(MediaType.APPLICATION_JSON).content(stored))
                .andExpect(status().isOk());
        assertThat(storedWorkflows.listIds()).containsExactlyInAnyOrder("payroll", "other");
        mvc.perform(delete("/api/workflows/payroll")).andExpect(status().isNoContent());
    }

    @Test
    void a_plain_user_runs_a_workflow_they_may_not_change() throws Exception {
        caller.set(BOB);
        mvc.perform(post("/api/workflows/payroll/run").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
    }

    private String config(String name) throws Exception {
        return json.writeValueAsString(LlmConfig.of(name, StandardLlmModelProvider.ANTHROPIC, "claude-" + name)
                .withApiKey("key"));
    }

    /** What the namespace starter's filter does: the request runs in its namespace, for its caller. */
    private Filter scopeOfTheCaller() {
        ThreadBoundScopeSupplier scope = (ThreadBoundScopeSupplier) registry.get(ScopeSupplier.class);
        return (request, response, chain) -> {
            try {
                scope.callIn(Scope.of(ACME, caller.get()), () -> {
                    chain.doFilter(request, response);
                    return null;
                });
            } catch (java.io.IOException | jakarta.servlet.ServletException | RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
    }
}
