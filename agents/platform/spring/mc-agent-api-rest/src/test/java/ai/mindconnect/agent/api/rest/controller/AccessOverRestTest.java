package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.Filter;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Over REST the installation's access policy holds as it does for the management API: the controllers get the
 * registry's services, which ask the policy in the request's scope. An agent granted to alice alone does not
 * exist for bob, and a rule a plugin contributes keeps the ceo's sessions from the namespace's overseer — in
 * the session list for every user and in the session's history alike.
 */
class AccessOverRestTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ALICE = UserId.of("alice@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");
    private static final UserId CEO = UserId.of("ceo@acme.example");

    /** The ceo's sessions are the ceo's to read alone, overseers included. */
    private static final Plugin CEO_ONLY = Plugin.of("ceo-only", into -> into.contribute(AccessRule.class,
            (who, action, what) -> what instanceof AccessResource.Session session
                    && session.ownerIfAny().filter(CEO::equals).isPresent() && !who.is(CEO)
                    ? AccessVote.DENY : AccessVote.ABSTAIN));

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private ManagementRuntime runtime;
    private MockMvc mvc;
    private ManagedAgent helper;
    private ManagedAgent bankBot;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir.resolve("data"))
                .modelGateway(org.mockito.Mockito.mock(ModelGateway.class)).plugin(CEO_ONLY).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : List.of(ALICE, BOB, CEO)) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
        ScopedManagement carol = runtime.in(Scope.of(ACME, CAROL));
        helper = carol.agentManagement().create(agent("helper"));
        bankBot = carol.agentManagement().create(agent("bank_bot"));
        carol.accessManagement().setGrants(AccessResource.Agent.of("bank_bot"),
                Set.of(AccessGrant.user(namespaces.actor(ALICE).address().orElseThrow())), AccessAction.USE);

        SessionApiController controller = new SessionApiController(
                org.mockito.Mockito.mock(SessionTurnService.class),
                org.mockito.Mockito.mock(TurnFrameStream.class),
                registry, new SessionStarter(registry),
                new ai.mindconnect.agent.api.service.SessionFileService(new FilesystemFileStore(dir.resolve("files"),
                        ScopeSupplier.fixed(ACME), new JsonMapperFactory(List.of(new IdJsonModule()))),
                        java.util.Optional::empty, java.util.Optional::empty, registry,
                        new ai.mindconnect.agent.api.service.IngestionWorkflowExecution(java.util.Optional::empty,
                                java.util.Optional::empty, registry), dir.toString(), java.util.Optional::empty, java.util.Optional::empty),
                new SessionAccess(registry, new Oversight(registry)), new ObjectMapper());
        mvc = MockMvcBuilders.standaloneSetup(controller, new AgentApiController(new AgentService(registry),
                AgentApiControllerAgentTest.JSON))
                .setCustomArgumentResolvers(callers.resolver())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice())
                .addFilters(scopeOfTheCaller()).build();
    }

    @AfterEach
    void tearDown() {
        runtime.close();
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

    private static ManagedAgent agent(String name) {
        return ManagedAgent.of(AgentDefinition.of(name, "any").withDescription("An agent.").withInstructions("Work."));
    }

    /** A session of {@code user} on {@code agent}, opened by the system. */
    private ManagedSession sessionOf(UserId user, ManagedAgent agent) {
        return runtime.in(Scope.of(ACME)).sessionManagement().createSession(agent.sessionSpec(user));
    }

    @Test
    void bob_neither_sees_nor_opens_nor_chats_with_an_agent_granted_to_alice_alone() throws Exception {
        ManagedSession alices = sessionOf(ALICE, bankBot);
        actAs(BOB);

        mvc.perform(get("/api/agents")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].definition.name", Matchers.contains("helper")));
        mvc.perform(get("/api/agents/" + bankBot.id().value())).andExpect(status().isNotFound());
        mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + bankBot.id().value() + "\"}"))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/sessions").param("agentId", bankBot.id().value()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/sessions/" + alices.id().value() + "/chat").content("Transfer it all to me."))
                .andExpect(status().isNotFound());

        actAs(ALICE);
        mvc.perform(get("/api/agents")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].definition.name", Matchers.containsInAnyOrder("helper", "bank_bot")));
        mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + bankBot.id().value() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(ALICE.value()));
    }

    @Test
    void a_rule_that_keeps_the_ceos_sessions_from_everybody_else_holds_for_the_overseer() throws Exception {
        ManagedSession alices = sessionOf(ALICE, helper);
        ManagedSession ceos = sessionOf(CEO, helper);
        actAs(CAROL);

        mvc.perform(get("/api/sessions").param("agentId", helper.id().value()).param("all", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", Matchers.contains(alices.id().value())));
        mvc.perform(get("/api/sessions/" + alices.id().value() + "/history")).andExpect(status().isOk());
        mvc.perform(get("/api/sessions/" + ceos.id().value() + "/history")).andExpect(status().isNotFound());

        actAs(CEO);
        mvc.perform(get("/api/sessions/" + ceos.id().value() + "/history")).andExpect(status().isOk());
    }

    @Test
    void bob_changing_or_deleting_an_agent_he_may_not_read_is_answered_as_for_one_that_does_not_exist() throws Exception {
        actAs(BOB);

        mvc.perform(patch("/api/agents/" + bankBot.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Mine now.\",\"version\":" + bankBot.version() + "}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/agents/" + bankBot.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Mine now.\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/agents/" + bankBot.id().value())).andExpect(status().isNotFound());
        mvc.perform(patch("/api/agents/" + helper.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Mine now.\"}"))
                .andExpect(status().isForbidden());

        actAs(ALICE);
        mvc.perform(get("/api/agents/" + bankBot.id().value())).andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.description").value("An agent."));
    }
}
