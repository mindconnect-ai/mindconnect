package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.Plugin;

/**
 * Who may do what with a session, in one namespace with two users, an admin and a support agent. anna
 * opens a session and asks in it; ben, a user like her, neither finds nor lists it — to him it does not
 * exist. carol created the namespace and is its admin: she reads anna's session and deletes it, but may
 * not ask in it. sam is in the group {@code support}, which a plugin of the program brings with a group
 * provider and a rule of its own: support reads every session of the namespace, and changes none.
 *
 * <p>Prints what each of them gets.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.AccessDemo}
 */
public final class AccessDemo {

    static final Namespace ACME = new Namespace("acme");
    static final UserId ANNA = UserId.of("anna");
    static final UserId BEN = UserId.of("ben");
    static final UserId CAROL = UserId.of("carol");
    static final UserId SAM = UserId.of("sam");
    static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Answers briefly.")
            .withInstructions("Answer in one short sentence.");

    private AccessDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("access-demo"))
                .plugin(supportTeam())
                .build()) {
            run(runtime);
        }
    }

    /**
     * The support team: sam is in the group {@code support} — an identity provider's token would say so,
     * here the group provider does — and support may read every session, which the default rules let
     * nobody but the owner and the overseers do. Contributed at the default order, the rule is asked before
     * the installation's own.
     */
    static Plugin supportTeam() {
        return Plugin.of("support-team", registry -> {
            registry.contribute(GroupProvider.class,
                    (user, namespace) -> user.equals(SAM) ? Set.of("support") : Set.of());
            registry.contribute(AccessRule.class, new SupportReadsSessions());
        });
    }

    /**
     * Support reads every session. It says so as a filter too, so that a list of sessions is still asked
     * for in the store's query: every session to support, none by this rule to anybody else.
     */
    record SupportReadsSessions() implements AccessRule {

        @Override
        public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
            return who.inGroup("support") && action == AccessAction.READ && what instanceof AccessResource.Session
                    ? AccessVote.ALLOW : AccessVote.ABSTAIN;
        }

        @Override
        public Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
            return Optional.of(who.inGroup("support") && action == AccessAction.READ
                    && type == AccessResource.Session.class ? AccessFilter.all() : AccessFilter.none());
        }
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static SessionId run(LocalManagementRuntime runtime) {
        // carol creates the namespace, and so is its admin; anna, ben and sam work in it as users.
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        ManagementRuntime anna = runtime.in(Scope.of(ACME, ANNA));
        SessionId annasSession;
        try (ManagedSessionHandle session = anna.openSession(SessionSpec.of(ASSISTANT))) {
            System.out.println("anna asks: " + session.ask("What is a thermos bottle for?"));
            annasSession = session.sessionId();
        }

        // To ben, anna's session does not exist: not found, not listed.
        ManagementRuntime ben = runtime.in(Scope.of(ACME, BEN));
        System.out.println("ben finds anna's session: " + ben.openExistingSession(annasSession).isPresent());
        System.out.println("ben lists " + ben.sessionManagement().getSessions().size() + " sessions");

        // sam reads it through the support rule, and may not change it.
        ManagementRuntime sam = runtime.in(Scope.of(ACME, SAM));
        System.out.println("sam reads " + sam.sessionManagement().getMessages(annasSession).size() + " messages");
        try {
            sam.sessionManagement().rename(annasSession, "Read by support");
        } catch (AccessDeniedException refused) {
            System.out.println("sam may not rename it: " + refused.getMessage());
        }

        // carol, the admin, reads it and deletes it, but may not ask in it.
        ManagementRuntime carol = runtime.in(Scope.of(ACME, CAROL));
        try (ManagedSessionHandle session = carol.openExistingSession(annasSession).orElseThrow()) {
            System.out.println("carol reads " + session.getMessages().size() + " messages");
            try {
                session.ask("Anything else?");
            } catch (AccessDeniedException refused) {
                System.out.println("carol may not ask in it: " + refused.getMessage());
            }
            session.delete();
        }
        System.out.println("anna finds her session after carol deleted it: " + anna.openExistingSession(annasSession).isPresent());
        return annasSession;
    }
}
