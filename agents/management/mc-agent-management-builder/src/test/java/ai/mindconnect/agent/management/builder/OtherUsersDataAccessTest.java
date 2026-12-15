package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * Who sees other users' data — their sessions' usage, traces and working memory, their tasks, what agents remember
 * about them — as the UIs ask the runtime's guard: {@code READ} on every user's sessions. Carol, who manages the
 * namespace, and the system may; Anna and Ben, its users, see only their own; nobody sees nothing. Asked for a
 * named user from another user's request, the answer is that user's.
 */
class OtherUsersDataAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ANNA = UserId.of("anna@acme.example");
    private static final UserId BEN = UserId.of("ben@acme.example");
    private static final AccessResource EVERY_SESSION = AccessResource.Session.any();

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : new UserId[] {ANNA, BEN}) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_manager_and_the_system_see_every_users_data_a_user_their_own_alone_and_nobody_none() {
        assertThat(guard(Scope.of(ACME, CAROL)).allows(AccessAction.READ, EVERY_SESSION)).isTrue();
        assertThat(guard(Scope.system(ACME)).allows(AccessAction.READ, EVERY_SESSION)).isTrue();

        AccessGuard anna = guard(Scope.of(ACME, ANNA));
        assertThat(anna.allows(AccessAction.READ, EVERY_SESSION)).isFalse();
        assertThat(anna.allows(AccessAction.READ, new AccessResource.Session(null, ANNA))).isTrue();
        assertThat(anna.allows(AccessAction.READ, new AccessResource.Session(null, BEN))).isFalse();

        AccessGuard nobody = guard(Scope.of(ACME));
        assertThat(nobody.allows(AccessAction.READ, EVERY_SESSION)).isFalse();
        assertThat(nobody.allows(AccessAction.READ, new AccessResource.Session(null, ANNA))).isFalse();
    }

    @Test
    void asked_for_a_named_user_the_guard_answers_for_that_user_in_the_namespace_of_the_work() {
        AccessGuard bensRequest = guard(Scope.of(ACME, BEN));

        assertThat(bensRequest.allows(CAROL, AccessAction.READ, EVERY_SESSION)).isTrue();
        assertThat(bensRequest.allows(ANNA, AccessAction.READ, EVERY_SESSION)).isFalse();
        assertThat(bensRequest.allows(ANNA, AccessAction.READ, new AccessResource.Session(null, ANNA))).isTrue();
        assertThat(guard(Scope.of(Namespace.DEFAULT, BEN)).allows(CAROL, AccessAction.READ, EVERY_SESSION))
                .as("Carol manages acme, not the default namespace")
                .isFalse();
    }

    private AccessGuard guard(Scope scope) {
        return runtime.in(scope).accessGuard();
    }
}
