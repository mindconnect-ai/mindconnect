package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * One runtime, two namespaces. Each keeps an agent named {@code assistant}, stored through the
 * management API with instructions of its own; anna asks both the same question and gets two answers.
 * The namespace is not on the session or the agent: it is the scope the call runs in, so each namespace
 * sees only its own agent and its own sessions.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.NamespaceDemo}
 */
public final class NamespaceDemo {

    private NamespaceDemo() {
    }

    public static void main(String[] args) throws IOException {
        UserId anna = UserId.of("anna");
        Scope acme = Scope.of(new Namespace("acme"), anna);
        Scope globex = Scope.of(new Namespace("globex"), anna);

        try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("namespace-demo"))
                .build()) {
            // The same name in both namespaces, with different instructions.
            runtime.runIn(acme, () -> runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "gpt-6-luna")
                    .withDescription("Answers for Acme.")
                    .withInstructions("You work for Acme, which makes rocket skates. One sentence."))));
            runtime.runIn(globex, () -> runtime.agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "gpt-6-luna")
                    .withDescription("Answers for Globex.")
                    .withInstructions("You work for Globex, which makes doomsday devices. One sentence."))));

            for (Scope scope : List.of(acme, globex)) {
                runtime.runIn(scope, () -> {
                    AgentDefinition assistant = runtime.agentManagement().findByName("assistant").orElseThrow().definition();
                    try (SessionHandle session = runtime.openSession(SessionSpec.of(anna, assistant))) {
                        System.out.println(scope.namespace().value() + ": "
                                + runtime.turnService().ask(session.getSessionId(), "Who do you work for, and what do you make?"));
                    }
                });
            }
            for (Scope scope : List.of(acme, globex, Scope.local())) {
                int numberOfSessions = runtime.runIn(scope, () -> runtime.sessionManagement().getSessions(anna).size());
                System.out.println("anna's sessions in " + scope.namespace().value() + ": " + numberOfSessions);
            }
        }
    }
}
