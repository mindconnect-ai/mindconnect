package ai.mindconnect.demo.sdk;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/**
 * Talking to a turn while it runs: the first message starts a turn without waiting, a steering
 * message goes into it while the model is still at work — it is read before the model is asked
 * again — and a follow-up waits in line until the turn has ended. {@code attach} follows each turn
 * to its end.
 *
 * <p>Makes paid calls to OpenAI ({@code OPENAI_API_KEY}).
 */
public final class SdkSteeringDemo {

    private SdkSteeringDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = new AgentDefinition("assistant", "Compares vendors.",
                "You compare vendors of office chairs: A, B and C.",
                ModelSettings.ofModel(OpenAi.CONFIG), List.of(), 10, Map.of());

        try (SessionRuntime runtime = new SessionRuntimeBuilder().model(OpenAi.config()).build()) {
            Session session = runtime.openSession(assistant);
            Turn turn = runtime.followUp(session, "Compare the vendors in detail.");
            if (!runtime.steer(turn, "Skip vendor C, they went out of business.")) {
                System.out.println("(the turn had already ended)");
            }
            Turn summary = runtime.followUp(session, "Then summarise it in three lines.");

            System.out.printf("%n[%s]%n", runtime.attach(turn, Console::print).status());
            System.out.printf("%n[%s]%n", runtime.attach(summary, Console::print).status());
        }
    }
}
