package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/** A model that answers every turn the same and names every session the same; it keeps what the turns asked. */
final class AnsweringModel implements ModelGateway {

    static final String ANSWER = "Answered.";

    /** What the turns asked, oldest first; the background calls for a title are not among them. */
    final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

    @Override
    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
        if (requestId.startsWith("session-title")) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), new Usage(1, 1));
        }
        prompts.add(request);
        return LlmAnswer.of(List.of(TurnMessage.assistant(ANSWER)), new Usage(10, 1));
    }

    @Override
    public void cancel(String requestId) {
    }
}
