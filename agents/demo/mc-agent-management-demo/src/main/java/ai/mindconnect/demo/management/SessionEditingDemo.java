package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/**
 * What is done to a session beside talking in it, through {@code SessionManagement}: a user's sessions
 * are listed and one is renamed; the session's agent is changed in the middle of the conversation
 * ({@code changeAgent}) and the next answer comes from the other agent — one answers in English and
 * signs "(E)", the other in German and signs "(D)"; then the messages from the second question on are
 * deleted ({@code deleteMessagesFrom}) and the question is asked again — the German answer that was
 * given first is gone from what the session keeps and from what the model is told.
 *
 * <p>Prints the list before and after the rename, the two answers with the agent that gave them, the
 * session's messages with their sequence before the deletion, and the messages after the question was
 * asked again.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.SessionEditingDemo}
 */
public final class SessionEditingDemo {

    static final UserId ADA = UserId.of("ada");
    static final AgentDefinition ENGLISH = AgentDefinition.of("english", "gpt-6-luna")
            .withDescription("Answers in English.")
            .withInstructions("Answer in one short sentence, in English. End every answer with (E).");
    static final AgentDefinition GERMAN = AgentDefinition.of("german", "gpt-6-luna")
            .withDescription("Answers in German.")
            .withInstructions("Answer in one short sentence, in German. End every answer with (D).");
    static final String FIRST_QUESTION = "What is a thermos bottle for?";
    static final String SECOND_QUESTION = "And what is a kettle for?";

    private SessionEditingDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("session-editing-demo"))
                .build()) {
            run(runtime);
        }
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static SessionId run(LocalManagementRuntime runtime) {
        ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
        SessionManagement sessionManagement = ada.sessionManagement();
        sessionManagement.rename(sessionManagement.createSession(SessionSpec.of(ENGLISH)).id(), "Shopping list");
        SessionId kitchen = sessionManagement.createSession(SessionSpec.of(ENGLISH)).id();
        sessionManagement.rename(kitchen, "Kitchen");
        print(sessionManagement);

        sessionManagement.rename(kitchen, "Household questions");
        print(sessionManagement);

        ask(ada, kitchen, FIRST_QUESTION);
        sessionManagement.changeAgent(kitchen, GERMAN);
        ask(ada, kitchen, SECOND_QUESTION);
        printMessages(sessionManagement, kitchen);

        // The API deletes by sequence; which sequence the second question has is looked up in the messages.
        long secondQuestion = sessionManagement.getMessages(kitchen).stream()
                .filter(message -> message.message().type() == TurnMessage.Type.USER
                        && SECOND_QUESTION.equals(message.message().text()))
                .mapToLong(ManagedMessage::sequence)
                .findFirst().orElseThrow();
        sessionManagement.deleteMessagesFrom(kitchen, secondQuestion);
        System.out.println("deleted from sequence " + secondQuestion + ", asked again:");
        ask(ada, kitchen, SECOND_QUESTION);
        printMessages(sessionManagement, kitchen);
        return kitchen;
    }

    /** Asks in the session and prints the answer under the name of the agent the session runs on now. */
    private static void ask(ManagementRuntime runtime, SessionId session, String question) {
        String agent = runtime.sessionManagement().findAgent(session).orElseThrow().name();
        try (ManagedSessionHandle handle = runtime.openExistingSession(session).orElseThrow()) {
            System.out.println(agent + " answers \"" + question + "\": " + handle.ask(question));
        }
    }

    private static void print(SessionManagement sessionManagement) {
        System.out.println("ada's sessions:");
        sessionManagement.getSessions(ADA).forEach(managed -> System.out.printf("  %-20s %s%n", managed.title().orElse(""), managed.status()));
    }

    private static void printMessages(SessionManagement sessionManagement, SessionId session) {
        System.out.println("messages:");
        sessionManagement.getMessages(session).forEach(message -> System.out.printf("  %d %-9s %s%n", message.sequence(),
                message.message().type(), message.message().text()));
    }
}
