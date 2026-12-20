package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.namespace.access.check.AccessCheckedSkillRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowDataRepository;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A bundled skill is installed by a migration through the skills as the registry hands them out: at start-up as
 * the system, on Install → Initial data updates as the user who applies it — a manager installs it, anybody else is
 * refused, as for an agent. The bundled skill is {@code pull-request-review} under {@code skill-test/}.
 */
class InitialDataUpdateServiceSkillAccessTest {

    private static final Namespace TEST = new Namespace("test");
    private static final String SKILL = "skill:pull-request-review";
    private static final UserId MANAGER = UserId.of("max");
    private static final UserId BEN = UserId.of("ben");

    private final ScopeSupplier scope = ScopeSupplier.withHome(TEST);
    private final AccessGuard managersManage = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(scope.get().user(), action, what);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return user == null || action != AccessAction.MANAGE || user.equals(MANAGER);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
            }
        }
    };
    private final SkillRepository skills = new AccessCheckedSkillRepository(new InMemorySkillRepository(scope),
            managersManage, new AccessGrantFollower() {
                @Override
                public void onRenamed(AccessResource from, AccessResource to) {
                }

                @Override
                public void onDeleted(AccessResource what) {
                }
            });
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule()).disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final InitialDataUpdateService service = new InitialDataUpdateService(new InMemoryLlmConfigRepository(TenantScope.local()),
            new RepositoryAgentManagement(new InMemoryAgentRepository(scope)), skills,
            new InMemoryWorkflowDataRepository(),
            mapper,
            Optional.empty(), new BundledSeedReader(mapper, "classpath*:skill-test/", ClasspathPattern::resolve,
                    new JsonMapperFactory(List.of(new LlmJsonModule()))));

    private <T> T as(UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(TEST, user), body);
    }

    @Test
    void the_system_installs_a_bundled_skill() {
        assertThat(service.apply(SKILL)).isTrue();

        assertThat(skills.findByName("pull-request-review")).isPresent();
    }

    @Test
    void a_manager_installs_it_and_a_user_who_may_not_manage_is_refused() throws Exception {
        assertThatThrownBy(() -> as(BEN, () -> service.apply(SKILL))).isInstanceOf(AccessDeniedException.class);
        assertThat(skills.findByName("pull-request-review")).isEmpty();

        assertThat(as(MANAGER, () -> service.apply(SKILL))).isTrue();
        assertThat(skills.findByName("pull-request-review")).isPresent();
    }
}
