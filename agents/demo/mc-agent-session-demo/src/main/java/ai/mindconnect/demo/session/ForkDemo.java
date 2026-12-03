package ai.mindconnect.demo.session;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Trying a second approach from where a session stands: {@code fork} copies the session with everything
 * said so far, and from then on the two go their own ways. The original and the fork each get a
 * different follow-up; both remember the first exchange, neither the other's follow-up. At the end the
 * user's sessions are listed, newest first — the fork among them.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ForkDemo}
 */
public final class ForkDemo {

    private ForkDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = AgentDefinition.of("assistant", "Remembers what it is told.",
                "You remember what the user tells you. Answer in one short sentence.");

        // What a host asks beyond the facade — here the list of a user's sessions — it asks the services of this registry.
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .registry(registry)
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {
            Session original = runtime.open(SessionSpec.of(assistant));
            System.out.println("[original] " + runtime.ask(original.id(), "Remember the code word: falcon."));

            Session fork = runtime.open(SessionSpec.forkOf(original));

            System.out.println("[original] " + runtime.ask(original.id(), "Also remember the number 7."));
            System.out.println("[fork]     " + runtime.ask(fork.id(), "Also remember the colour blue."));

            String question = "List everything I asked you to remember.";
            System.out.println("[original] " + runtime.ask(original.id(), question));
            System.out.println("[fork]     " + runtime.ask(fork.id(), question));

            System.out.println("Sessions, newest first:");
            for (Session session : registry.get(SessionService.class).list(SessionSpec.LOCAL_USER)) {
                String name = session.id().equals(fork.id()) ? "fork" : "original";
                System.out.println("  " + session.id().value() + " (" + name + ", "
                        + runtime.getMessages(session.id()).size() + " messages)");
            }
        }
    }
}
