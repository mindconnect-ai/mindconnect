package ai.mindconnect.agent.api.service.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;

/**
 * Groups and grants as the REST API keeps them: a missing group is NOT_FOUND, a request the management refuses
 * INVALID, an unknown kind INVALID; deleting the grants of an open definition changes nothing; a refusal of access
 * stays one.
 */
class AccessApiServiceTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");

    private final ScopeSupplier scopeSupplier = ScopeSupplier.withHome(Scope.of(ACME, CAROL));
    /** The access management of each namespace asked for, kept in memory; only "acme" is managed. */
    private final Map<Namespace, Kept> kept = new LinkedHashMap<>();
    private final AccessApiService service = new AccessApiService((ManagementRuntime) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[] {ManagementRuntime.class},
            (proxy, method, args) -> kept.computeIfAbsent(scopeSupplier.get().namespace(), Kept::new)));

    @Test
    void a_group_is_put_read_listed_and_deleted_and_a_missing_one_is_not_found() {
        Group support = service.putGroup("support", new GroupEdit(Set.of("Ben@Acme.example", "anna@acme.example")));

        assertThat(support).isEqualTo(new Group("support", List.of("anna@acme.example", "ben@acme.example")));
        assertThat(service.getGroups()).containsExactly(support);
        assertThat(service.getGroup("support")).isEqualTo(support);
        service.deleteGroup("support");
        assertCode(() -> service.getGroup("support"), "NOT_FOUND");
        assertCode(() -> service.deleteGroup("support"), "NOT_FOUND");
    }

    @Test
    void a_grant_is_put_read_and_deleted_and_deleting_none_is_no_change() {
        List<AccessGrant> grants = service.putGrant("agents", "helpdesk", new GrantEdit(Set.of("group:support"), null));

        assertThat(grants).singleElement().satisfies(grant -> {
            assertThat(grant.grantees()).containsExactly("group:support");
            assertThat(grant.action()).isEqualTo(AccessAction.USE);
        });
        service.deleteGrants("agents", "helpdesk");
        service.deleteGrants("agents", "helpdesk");
        assertThat(service.getGrants("agents", "helpdesk")).isEmpty();
    }

    @Test
    void what_the_management_refuses_is_invalid_an_unknown_kind_too_and_a_refusal_of_access_stays_one() throws Exception {
        assertCode(() -> service.putGrant("tools", "bank_*", new GrantEdit(Set.of(""), null)), "INVALID");
        assertCode(() -> AccessApiService.resource("sessions", "x"), "INVALID");
        assertThat(AccessApiService.resource("llm-configs", "opus")).isEqualTo(AccessResource.LlmConfig.of("opus"));
        assertThat(AccessApiService.resource("workflows", "payroll")).isEqualTo(AccessResource.Workflow.of("payroll"));
        scopeSupplier.callIn(Scope.of(Namespace.DEFAULT, CAROL), () -> {
            assertThatThrownBy(service::getGroups).as("the caller's own namespace, which they do not manage")
                    .isInstanceOf(AccessDeniedException.class);
            return null;
        });
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }

    /** One namespace's groups and grants; one that is not "acme" is managed by nobody. */
    private static final class Kept implements AccessManagement {

        private final Namespace where;
        private NamespaceDefinition namespace;

        Kept(Namespace where) {
            this.where = where;
            this.namespace = NamespaceDefinition.create(where, where.value(), List.of(Email.of("carol@acme.example")),
                    Instant.now(), null);
        }

        private void manage() {
            if (!where.equals(ACME)) {
                throw new AccessDeniedException(new AccessPrincipal(CAROL, where, Set.of()), AccessAction.MANAGE,
                        AccessResource.Namespace.of(where.value()));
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
            return namespace.groups();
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
}
