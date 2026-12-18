package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.scope.ScopeSupplier;
import java.lang.reflect.Proxy;
import java.util.Optional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.DefaultManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.service.SessionLifecycle;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.UserId;

/** The agents and sessions the chat's components are drawn from in a test. */
public final class ChatFixture {

    private ChatFixture() {
    }

    /** A stored agent of that name, on that prompt and LLM configuration, without tools. */
    public static ManagedAgent agent(String name, String description, String prompt, String model) {
        return agent(name, description, prompt, model, List.of());
    }

    public static ManagedAgent agent(String name, String description, String prompt, String model,
                                     List<ToolBinding> tools) {
        Optional<Instant> now = Optional.of(Instant.now());
        return new ManagedAgent(AgentId.of(UUID.randomUUID().toString()),
                AgentDefinition.of(name, model)
                        .withDescription(description)
                        .withInstructions(prompt)
                        .withToolBindings(tools)
                        .withMaxRounds(5),
                Optional.empty(), Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE, now, now, 1);
    }

    /**
     * The management's lifecycle for a test that only reads sessions: no turn is under way, and what
     * it would say about a session nobody hears.
     */
    public static SessionLifecycle lifecycleWithoutTurns(SessionRepository stored) {
        return new SessionLifecycle(stored, ScopeSupplier.local(), session -> Optional.empty(), session -> SessionStatus.IDLE,
                new SessionEventPublisher() {
                    @Override
                    public void publish(TurnEvent event) {
                    }

                    @Override
                    public void publish(SessionLifecycleEvent event) {
                    }
                }, List.of());
    }

    /**
     * A runtime over {@code management} whose guard lets a session's owner write it and nobody else, as the access
     * plugin does; it opens an existing session as a handle on itself and offers nothing more.
     */
    public static ManagementRuntime ownerOnlyRuntime(SessionManagement management) {
        AccessGuard ownerWrites = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return what instanceof AccessResource.Session session && user != null && user.equals(session.owner());
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                throw new UnsupportedOperationException();
            }
        };
        ManagementRuntime[] self = new ManagementRuntime[1];
        self[0] = (ManagementRuntime) Proxy.newProxyInstance(ChatFixture.class.getClassLoader(),
                new Class<?>[] {ManagementRuntime.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "sessionManagement" -> management;
                    case "accessGuard" -> ownerWrites;
                    case "openExistingSession" -> management.findSession((SessionId) args[0])
                            .map(session -> new DefaultManagedSessionHandle(self[0], session.id()));
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return self[0];
    }

    /** A chat of {@code user} on {@code agent}, in those directories. */
    public static ManagedSession session(String user, ManagedAgent agent, String workingDirectory,
                                         List<String> additionalDirectories) {
        return new ManagedSession(SessionId.of(UUID.randomUUID().toString()), UserId.of(user), Optional.empty(),
                agent == null ? Optional.empty() : Optional.of(new SessionAgent(agent.definition(), false, Optional.empty())),
                Optional.empty(), ManagedSession.CHAT,
                SessionStatus.IDLE, new SessionDirectories(Optional.ofNullable(workingDirectory).map(java.nio.file.Path::of),
                        additionalDirectories.stream().map(java.nio.file.Path::of).toList()),
                Instant.now(), agent == null ? Map.of() : Map.of(ManagedSession.AGENT_ID, agent.id().value()));
    }
}
