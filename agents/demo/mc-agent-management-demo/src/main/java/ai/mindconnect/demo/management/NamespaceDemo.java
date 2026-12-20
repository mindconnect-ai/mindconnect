package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * One runtime, two namespaces. Each keeps an agent named {@code assistant}, stored through the
 * management API with instructions of its own; anna asks both the same question and gets two answers.
 * The namespace is not on the session or the agent: it is the scope the call runs in, so each namespace
 * sees only its own agent and its own sessions. A session handle keeps the scope it was opened in.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.NamespaceDemo}
 */
public final class NamespaceDemo {

    private NamespaceDemo() {
    }

    static final UserId ANNA = UserId.of("anna");
    static final Namespace ACME = new Namespace("acme");
    static final Namespace GLOBEX = new Namespace("globex");
    static final AgentDefinition ACME_ASSISTANT = AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Answers for Acme.")
            .withInstructions("You work for Acme, which makes rocket skates. One sentence.");
    static final AgentDefinition GLOBEX_ASSISTANT = AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Answers for Globex.")
            .withInstructions("You work for Globex, which makes doomsday devices. One sentence.");

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("namespace-demo"))
                .build()) {
            run(runtime).forEach(System.out::println);
        }
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static List<String> run(LocalManagementRuntime runtime) {
        // The same name in both namespaces, with different instructions; stored by each namespace's system,
        // as an installation sets up its namespaces: anna uses the agents, she does not manage them.
        runtime.in(Scope.system(ACME)).agentManagement().create(ManagedAgent.of(ACME_ASSISTANT));
        runtime.in(Scope.system(GLOBEX)).agentManagement().create(ManagedAgent.of(GLOBEX_ASSISTANT));

        List<String> lines = new ArrayList<>();
        for (Namespace namespace : List.of(ACME, GLOBEX)) {
            // Opened in the namespace for anna, the handle stays there.
            try (ManagedSessionHandle session = runtime.in(Scope.of(namespace, ANNA)).openSession(runtime.in(Scope.system(namespace))
                    .agentManagement().findAgentByName("assistant").orElseThrow().id())) {
                lines.add(namespace.value() + ": " + session.ask("Who do you work for, and what do you make?"));
            }
        }
        for (Namespace namespace : List.of(ACME, GLOBEX, Namespace.DEFAULT)) {
            int numberOfSessions = runtime.in(Scope.of(namespace, ANNA)).sessionManagement().getSessions(ANNA).size();
            lines.add("anna's sessions in " + namespace.value() + ": " + numberOfSessions);
        }
        return lines;
    }
}
