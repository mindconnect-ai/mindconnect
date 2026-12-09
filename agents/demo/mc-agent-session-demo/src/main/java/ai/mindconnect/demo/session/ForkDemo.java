package ai.mindconnect.demo.session;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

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
        AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
                .withDescription("Remembers what it is told.")
                .withInstructions("You remember what the user tells you. Answer in one short sentence.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .build();
             SessionHandle original = runtime.openSession(SessionSpec.of(assistant))) {
            System.out.println("[original] " + runtime.turnService().ask(original.getSessionId(), "Remember the code word: falcon."));

            try (SessionHandle fork = runtime.openSession(SessionSpec.forkOf(original.getSession()))) {
                System.out.println("[original] " + runtime.turnService().ask(original.getSessionId(), "Also remember the number 7."));
                System.out.println("[fork]     " + runtime.turnService().ask(fork.getSessionId(), "Also remember the colour blue."));

                String question = "List everything I asked you to remember.";
                System.out.println("[original] " + runtime.turnService().ask(original.getSessionId(), question));
                System.out.println("[fork]     " + runtime.turnService().ask(fork.getSessionId(), question));

                System.out.println("Sessions, newest first:");
                for (Session session : runtime.sessionService().getSessions(SessionSpec.LOCAL_USER)) {
                    String name = session.id().equals(fork.getSessionId()) ? "fork" : "original";
                    System.out.println("  " + session.id().value() + " (" + name + ", "
                            + runtime.sessionService().getMessages(session.id()).size() + " messages)");
                }
            }
        }
    }
}
