package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.api.service.access.AccessEditingService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;

/** The JSON face of {@link AccessEditingService}: what it keeps, and 403, 404 and 400 for what it refuses. */
class AccessApiControllerTest {

    /** A namespace kept in memory; {@code manager} false refuses every call, as the policy does a user. */
    private static final class KeptAccess implements AccessManagement {

        NamespaceDefinition namespace = NamespaceDefinition.create(new Namespace("acme"), "Acme",
                List.of(Email.of("carol@acme.example")), java.time.Instant.now(), null);
        boolean manager = true;

        private void manage() {
            if (!manager) {
                throw new AccessDeniedException(new AccessPrincipal(null, new Namespace("acme"), Set.of()),
                        AccessAction.MANAGE, AccessResource.Namespace.of("acme"));
            }
        }

        @Override
        public Map<Email, NamespaceRole> getMembers() {
            manage();
            return Map.of();
        }

        @Override
        public void setMember(Email member, NamespaceRole role) {
            manage();
        }

        @Override
        public void deleteMember(Email member) {
            manage();
        }

        @Override
        public Map<String, Set<Email>> getGroups() {
            manage();
            return new LinkedHashMap<>(namespace.groups());
        }

        @Override
        public void setGroupMembers(String group, Set<Email> members) {
            manage();
            namespace = namespace.withGroup(group, members);
        }

        @Override
        public void deleteGroup(String group) {
            manage();
            namespace = namespace.withoutGroup(group);
        }

        @Override
        public List<AccessGrant> getGrants(AccessResource what) {
            manage();
            AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
            return namespace.grantsOn(probe.kind(), probe.name());
        }

        @Override
        public void setGrants(AccessResource what, Set<String> grantees, AccessAction action) {
            manage();
            namespace = namespace.withGrant(AccessGrant.on(what, grantees, action));
        }

        @Override
        public void clearGrants(AccessResource what) {
            manage();
            AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
            namespace = namespace.withoutGrants(probe.kind(), probe.name());
        }
    }

    private final KeptAccess access = new KeptAccess();
    private final ManagementRuntime runtime = (ManagementRuntime) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {ManagementRuntime.class}, (proxy, method, args) -> Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {ScopedManagement.class},
                    (scoped, call, none) -> call.getName().equals("accessManagement") ? access : null));
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AccessApiController(
                    new AccessEditingService(runtime, () -> Scope.of(new Namespace("acme"), UserId.of("carol")))))
            .setControllerAdvice(new ApiErrorAdvice()).build();

    @Test
    void a_manager_sets_a_group_and_restricts_an_agent_to_it_and_opens_it_again() throws Exception {
        mvc.perform(put("/api/access/groups/support").contentType(MediaType.APPLICATION_JSON)
                .content("{\"members\":[\"Anna@Acme.example\"]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("support"))
                .andExpect(jsonPath("$.members[0]").value("anna@acme.example"));
        mvc.perform(put("/api/access/grants/agents/helpdesk").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grantees\":[\"group:support\"]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].grantees[0]").value("group:support"));

        mvc.perform(get("/api/access/groups")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("support"))
                .andExpect(jsonPath("$[0].members[0]").value("anna@acme.example"));
        mvc.perform(get("/api/access/groups/support")).andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0]").value("anna@acme.example"));
        mvc.perform(get("/api/access/grants/agents/helpdesk")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].grantees[0]").value("group:support"))
                .andExpect(jsonPath("$[0].action").value("USE"));
        mvc.perform(delete("/api/access/grants/agents/helpdesk")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/access/groups/support")).andExpect(status().isNoContent());
        mvc.perform(get("/api/access/groups/support")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/access/groups/support")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/access/grants/agents/helpdesk")).andExpect(status().isNoContent());

        assertThat(access.namespace.grants()).isEmpty();
        assertThat(access.namespace.groups()).isEmpty();
    }

    @Test
    void an_llm_config_is_granted_by_its_name_and_a_workflow_by_its_id() throws Exception {
        mvc.perform(put("/api/access/grants/llm-configs/opus").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grantees\":[\"group:support\"]}")).andExpect(status().isOk());
        mvc.perform(put("/api/access/grants/workflows/payroll").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grantees\":[\"group:hr\"]}")).andExpect(status().isOk());

        mvc.perform(get("/api/access/grants/llm-configs/opus")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].kind").value("LLM_CONFIG"))
                .andExpect(jsonPath("$[0].name").value("opus"));
        mvc.perform(get("/api/access/grants/workflows/payroll")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].kind").value("WORKFLOW"))
                .andExpect(jsonPath("$[0].grantees[0]").value("group:hr"));
        mvc.perform(get("/api/access/grants/sessions/x")).andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("llm-configs or workflows")));
    }

    @Test
    void anybody_else_is_refused_and_a_kind_or_entry_that_names_nothing_is_a_bad_request() throws Exception {
        mvc.perform(put("/api/access/grants/tools/bank_*").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grantees\":[\"support\"]}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/access/grants/sessions/x")).andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("agents, tools")));
        access.manager = false;

        mvc.perform(get("/api/access/groups")).andExpect(status().isForbidden());
        mvc.perform(put("/api/access/groups/support").contentType(MediaType.APPLICATION_JSON)
                .content("{\"members\":[]}")).andExpect(status().isForbidden());
    }
}
