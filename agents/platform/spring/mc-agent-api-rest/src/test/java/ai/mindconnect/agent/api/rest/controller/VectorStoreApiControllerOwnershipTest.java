package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import jakarta.servlet.Filter;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The controller checks nothing itself: the registry's vector store service asks the installation's access
 * policy in the request's scope, and the controller maps its answers. A store granted to somebody else and
 * another user's chat upload store are not listed, and every store-addressed endpoint answers 404, as for a
 * store that does not exist; what the caller may see but not do answers 403.
 */
class VectorStoreApiControllerOwnershipTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ALICE = UserId.of("alice@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private LocalManagementRuntime runtime;
    private MockMvc mvc;
    private ManagedAgent helper;
    private String alicesStore;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir.resolve("data"))
                .modelGateway(mock(ModelGateway.class)).plugin(new FileStorePlugin()).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : List.of(ALICE, BOB)) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
        ManagementRuntime carol = runtime.in(Scope.of(ACME, CAROL));
        helper = carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("helper", "any")
                .withDescription("An agent.").withInstructions("Work.")));
        carol.accessManagement().setGrants(AccessResource.VectorStore.of("payroll"),
                Set.of(AccessGrant.user(namespaces.actor(ALICE).address().orElseThrow())), AccessAction.USE);
        ManagedSession alicesChat = runtime.in(Scope.system(ACME)).sessionManagement()
                .createSession(helper.sessionSpec(ALICE));
        asSystem(() -> {
            VectorStoreService stores = registry.get(VectorStoreService.class);
            stores.getOrCreate("handbook", VectorStoreSpec.of());
            stores.getOrCreate("payroll", VectorStoreSpec.of());
            alicesStore = stores.getOrCreateChatStore(alicesChat.id(), Optional.of(ALICE)).name();
        });

        mvc = mvc(new VectorStoreApiController(runtime, ai.mindconnect.agent.api.rest.config.HostJson.MAPPER));
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    private MockMvc mvc(VectorStoreApiController controller) {
        return MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver())
                .setControllerAdvice(new ApiErrorAdvice(), new AccessDeniedAdvice()).addFilters(scopeOfTheCaller()).build();
    }

    private void asSystem(Runnable body) {
        registry.get(ScopeSupplier.class).runIn(Scope.system(ACME), body);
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

    private void actAs(UserId user) {
        caller.set(user);
        callers.actAs(user.value());
    }

    @Test
    void a_store_granted_to_somebody_else_is_not_listed_and_not_found() throws Exception {
        actAs(BOB);

        mvc.perform(get("/api/vector-stores/stores")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name", Matchers.contains("handbook")));
        mvc.perform(get("/api/vector-stores/stores/{name}", "payroll")).andExpect(status().isNotFound());
        mvc.perform(get("/api/vector-stores/stores/{name}/entries", "payroll")).andExpect(status().isNotFound());
        mvc.perform(get("/api/vector-stores/stores/{name}/chunks", "payroll")).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", "payroll"), "{\"query\":\"salary\"}"))
                .andExpect(status().isNotFound());

        actAs(ALICE);
        mvc.perform(get("/api/vector-stores/stores")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name", Matchers.containsInAnyOrder("handbook", "payroll", alicesStore)));
        mvc.perform(get("/api/vector-stores/stores/{name}", "payroll")).andExpect(status().isOk());
        mvc.perform(get("/api/vector-stores/stores/{name}/entries", "payroll")).andExpect(status().isOk());
        mvc.perform(get("/api/vector-stores/stores/{name}/chunks", "payroll")).andExpect(status().isOk());
    }

    @Test
    void someone_elses_chat_store_is_not_found_whatever_is_asked_of_it() throws Exception {
        actAs(BOB);

        mvc.perform(get("/api/vector-stores/stores/{name}", alicesStore)).andExpect(status().isNotFound());
        mvc.perform(get("/api/vector-stores/stores/{name}/entries", alicesStore)).andExpect(status().isNotFound());
        mvc.perform(get("/api/vector-stores/stores/{name}/chunks", alicesStore)).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", alicesStore), "{\"query\":\"salary\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(json(put("/api/vector-stores/stores/{name}/documents/{id}", alicesStore, "notes"),
                "{\"chunks\":[{\"text\":\"planted\"}]}")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/vector-stores/stores/{name}/entries/{id}", alicesStore, "x"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/vector-stores/stores/{name}", alicesStore)).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", "session-no-such-chat"), "{\"query\":\"x\"}"))
                .andExpect(status().isNotFound());

        actAs(ALICE);
        mvc.perform(get("/api/vector-stores/stores/{name}", alicesStore)).andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()));
    }

    @Test
    void what_a_user_may_see_but_not_do_is_refused() throws Exception {
        actAs(BOB);

        mvc.perform(json(post("/api/vector-stores/stores"), "{\"name\":\"bobs-base\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/vector-stores/stores/{name}", "handbook")).andExpect(status().isForbidden());

        actAs(CAROL);
        mvc.perform(json(post("/api/vector-stores/stores"), "{\"name\":\"carols-base\"}")).andExpect(status().isOk());
        mvc.perform(delete("/api/vector-stores/stores/{name}", "handbook")).andExpect(status().isNoContent());
    }

    @Test
    void no_store_is_created_under_a_chat_stores_name() throws Exception {
        ManagedSession carolsChat = runtime.in(Scope.system(ACME)).sessionManagement()
                .createSession(helper.sessionSpec(CAROL));
        actAs(CAROL);

        mvc.perform(json(post("/api/vector-stores/stores"), "{\"name\":\"session-" + carolsChat.id().value() + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/vector-stores/stores"), "{\"name\":\"session-anything\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void ingestion_reads_the_file_as_the_caller() throws Exception {
        StoredFile alices = registry.get(ScopeSupplier.class).callIn(Scope.of(ACME, ALICE), () ->
                registry.get(FileStore.class).save("notes.txt", "text/plain",
                        new java.io.ByteArrayInputStream("secret".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        ALICE.value()));

        actAs(BOB);
        mvc.perform(json(post("/api/vector-stores/stores/{name}/ingest", "handbook"),
                "{\"fileId\":\"" + alices.id().value() + "\"}")).andExpect(status().isNotFound());
    }

    @Test
    void a_template_is_put_under_its_name_and_a_body_naming_another_is_refused() throws Exception {
        actAs(CAROL);

        mvc.perform(json(put("/api/vector-stores/templates/{name}", "legal"), "{\"embeddingConfig\":\"embeddings\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("legal"));
        mvc.perform(json(put("/api/vector-stores/templates/{name}", "legal"),
                        "{\"name\":\"other\",\"embeddingConfig\":\"embeddings\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(Matchers.containsString("names 'other'")));
        mvc.perform(json(put("/api/vector-stores/templates/{name}", "legal"), "{\"embedding\":\"embeddings\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(Matchers.containsString("embedding")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
