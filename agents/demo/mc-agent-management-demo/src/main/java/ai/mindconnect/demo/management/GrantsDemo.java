package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The agent {@code helpdesk} for the group {@code support} only, as a namespace's admin sets it up with
 * stored groups and grants — no code of her own. carol creates the namespace, makes the group with sam in
 * it and restricts the agent to it; sam lists the agent and asks it, ben, a user like him, neither lists
 * nor runs it. The {@code writer} agent has no grants and stays open to both.
 *
 * <p>Prints what each of them gets.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.GrantsDemo}
 */
public final class GrantsDemo {

    static final Namespace ACME = new Namespace("acme");
    static final UserId CAROL = UserId.of("carol");
    static final UserId SAM = UserId.of("sam");
    static final UserId BEN = UserId.of("ben");

    private GrantsDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("grants-demo"))
                .build()) {
            run(runtime);
        }
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static void run(LocalManagementRuntime runtime) {
        // carol creates the namespace and invites sam and ben as users.
        NamespaceService namespaceService = runtime.namespaceService();
        namespaceService.create(ACME.value(), "Acme", CAROL);
        Email samsEmail = namespaceService.actor(SAM).email();
        namespaceService.invite(ACME, CAROL, samsEmail, NamespaceRole.USER);
        namespaceService.invite(ACME, CAROL, namespaceService.actor(BEN).email(), NamespaceRole.USER);

        ManagementRuntime carol = runtime.in(Scope.of(ACME, CAROL));
        ManagedAgent helpdesk = carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("helpdesk", "gpt-6-luna")
                .withDescription("Answers support questions.").withInstructions("Answer in one short sentence.")));
        carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("writer", "gpt-6-luna")
                .withDescription("Writes.").withInstructions("Write one short sentence.")));

        // The group support with sam in it, and helpdesk for support only: stored with the namespace.
        AccessManagement access = carol.accessManagement();
        access.setGroupMembers("support", Set.of(samsEmail));
        access.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"), AccessAction.USE);

        ManagementRuntime sam = runtime.in(Scope.of(ACME, SAM));
        System.out.println("sam lists " + names(sam));
        try (ManagedSessionHandle session = sam.openSession(helpdesk.id())) {
            System.out.println("sam asks helpdesk: " + session.ask("How do I reset my password?"));
        }

        ManagementRuntime ben = runtime.in(Scope.of(ACME, BEN));
        System.out.println("ben lists " + names(ben));
        try {
            ben.openSession(helpdesk.id()).close();
        } catch (NotFoundException refused) {
            System.out.println("ben may not run helpdesk: " + refused.getMessage());
        }
    }

    private static java.util.List<String> names(ManagementRuntime management) {
        return management.agentManagement().getAgents().stream().map(agent -> agent.definition().name()).sorted().toList();
    }
}
