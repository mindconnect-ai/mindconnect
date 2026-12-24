package ai.mindconnect.agent.api.rest.memory;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.NewMemory;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The memory of a namespace's users over REST: its admin sees and deletes every user's entries, a member only
 * their own, and another user's entry is not found for them.
 */
class UserMemoryApiControllerTest {

    private static final AgentId SECRETARY = AgentId.of("secretary");

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new UserMemoryApiController(api.runtime));
        remember(ALICE, NewMemory.of(ALICE, "role", MemoryType.USER, "Buyer").withContent("c"));
        remember(ALICE, NewMemory.of(ALICE, "travel", MemoryType.PROJECT, "Egencia").withAgentId(SECRETARY)
                .withContent("c"));
        remember(BOB, NewMemory.of(BOB, "role", MemoryType.USER, "Engineer").withContent("c"));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    private void remember(UserId user, NewMemory memory) throws Exception {
        api.runtime.scopeSupplier().callIn(Scope.of(ACME, user),
                () -> api.runtime.get(UserMemoryService.class).write(memory));
    }

    @Test
    void anAdminSeesNarrowsAndDeletesEveryUsersEntries() throws Exception {
        api.actAs(CAROL);
        mvc.perform(get("/api/user-memories")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].description",
                        Matchers.containsInAnyOrder("Buyer", "Egencia", "Engineer")));
        mvc.perform(get("/api/user-memories").param("user", "ALI").param("agentId", "shared"))
                .andExpect(jsonPath("$.data[*].description", Matchers.contains("Buyer")));
        mvc.perform(get("/api/user-memories").param("agentId", "secretary"))
                .andExpect(jsonPath("$.data[*].description", Matchers.contains("Egencia")));

        mvc.perform(get("/api/user-memories/{user}/{name}", BOB.value(), "role")).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Engineer"));
        mvc.perform(get("/api/user-memories/{user}/{name}", ALICE.value(), "travel"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/user-memories/{user}/{name}", ALICE.value(), "travel").param("agentId", "secretary"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/user-memories").param("user", "alice"))
                .andExpect(jsonPath("$.data[*].description", Matchers.contains("Buyer")));
    }

    @Test
    void aMemberSeesAndDeletesOnlyTheirOwn() throws Exception {
        api.actAs(ALICE);
        mvc.perform(get("/api/user-memories")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].description", Matchers.containsInAnyOrder("Buyer", "Egencia")));
        mvc.perform(get("/api/user-memories/{user}/{name}", BOB.value(), "role")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/user-memories/{user}/{name}", BOB.value(), "role")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/user-memories/{user}/{name}", ALICE.value(), "role"))
                .andExpect(status().isNoContent());

        api.actAs(BOB);
        mvc.perform(get("/api/user-memories")).andExpect(jsonPath("$.data[*].description",
                Matchers.contains("Engineer")));
    }
}
