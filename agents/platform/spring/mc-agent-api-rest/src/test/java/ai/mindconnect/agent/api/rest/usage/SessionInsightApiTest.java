package ai.mindconnect.agent.api.rest.usage;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.api.rest.todo.SessionTodoApiController;
import ai.mindconnect.agent.api.rest.trace.SessionTraceApiController;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmUsage;
import ai.mindconnect.llm.management.port.in.LlmCostService;
import ai.mindconnect.plugin.Plugin;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;

/**
 * What a session shows beside its messages: usage and cost, traced model calls, the todo list and the sessions
 * under it. All of it is the session owner's; another user's session is not found.
 */
class SessionInsightApiTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;
    private ManagedSession session;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir, Plugin.of("no-prices", registry -> registry.provide(LlmCostService.class,
                () -> new LlmCostService() {
                    @Override
                    public LlmCost getCost(List<LlmUsage> usages) {
                        return new LlmCost(Map.of(), usages);
                    }

                    @Override
                    public List<LlmCost> getCosts(List<LlmUsage> usages) {
                        return usages.stream().map(usage -> new LlmCost(Map.of(), List.of(usage))).toList();
                    }
                })));
        mvc = api.mvc(new UsageApiController(api.runtime), new SessionTraceApiController(api.runtime),
                new SessionTodoApiController(api.runtime));
        session = api.sessionOf(ALICE);
        api.actAs(ALICE);
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aSessionWithoutCallsUsedAndCostNothingAndAnAgentSumsTheCallersSessions() throws Exception {
        mvc.perform(get("/api/sessions/{id}/usage", session.id().value())).andExpect(status().isOk())
                .andExpect(jsonPath("$.usage.total.inputTokens").value(0))
                .andExpect(jsonPath("$.usage.byModel.length()").value(0))
                .andExpect(jsonPath("$.cost.unpriced.length()").value(0))
                .andExpect(jsonPath("$.costByModel.length()").value(0));
        mvc.perform(get("/api/agents/{id}/usage", session.agentId().orElseThrow().value()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.usage.total.outputTokens").value(0));
        mvc.perform(get("/api/agents/{id}/usage", "none")).andExpect(status().isNotFound());
    }

    @Test
    void theTracedCallsOfASessionAreListedWithoutBodiesAndReadWithThem() throws Exception {
        LlmCallTrace call = traced(session.id());
        LlmCallTrace elsewhere = traced(api.sessionOf(ALICE).id());

        mvc.perform(get("/api/sessions/{id}/traces", session.id().value())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", Matchers.contains(call.id().value())))
                .andExpect(jsonPath("$.data[0].modelName").value("gpt"))
                .andExpect(jsonPath("$.data[0].promptTokens").value(12))
                .andExpect(jsonPath("$.data[0].cost").exists())
                .andExpect(jsonPath("$.data[0].requestJson").doesNotExist());
        mvc.perform(get("/api/sessions/{id}/traces/{trace}", session.id().value(), call.id().value()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestJson").value("{\"q\":1}"))
                .andExpect(jsonPath("$.responseEvents[0]").value("data: hi"));
        mvc.perform(get("/api/sessions/{id}/traces/{trace}", session.id().value(), elsewhere.id().value()))
                .andExpect(status().isNotFound());
    }

    @Test
    void theTodoListIsReadAndCleared() throws Exception {
        mvc.perform(get("/api/sessions/{id}/todos", session.id().value())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(delete("/api/sessions/{id}/todos", session.id().value())).andExpect(status().isNoContent());
    }

    @Test
    void anotherUsersSessionIsNotFound() throws Exception {
        String bobs = api.sessionOf(BOB).id().value();

        mvc.perform(get("/api/sessions/{id}/usage", bobs)).andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/{id}/traces", bobs)).andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/{id}/todos", bobs)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/{id}/todos", bobs)).andExpect(status().isNotFound());
    }

    @Test
    void whoMayReadButNotWriteASessionDoesNotClearItsTodoList() throws Exception {
        api.actAs(CAROL);

        mvc.perform(delete("/api/sessions/{id}/todos", session.id().value())).andExpect(status().isNotFound());
    }

    private LlmCallTrace traced(SessionId sessionId) throws Exception {
        LlmCallTrace call = new LlmCallTrace(TraceId.random(), new TraceContext(sessionId, TurnId.of("turn-1"), null, 0,
                "helper"), Instant.parse("2026-01-01T10:00:00Z"), 40, "main", "gpt", 12, 3, 0, 0, "stop",
                "{\"q\":1}", List.of("data: hi"), null, null, null);
        api.runtime.scopeSupplier().callIn(Scope.of(ACME, ALICE), () -> {
            api.runtime.get(LlmCallTraceRepository.class).save(call);
            return null;
        });
        return call;
    }
}
