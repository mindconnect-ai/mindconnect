package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * A model the test speaks for: every request is handed to the test, and the call stays open
 * until the test gives the answer — which is what lets a test say something while a model call
 * or a tool call is under way.
 */
final class ScriptedModel implements ModelGateway {

    private final BlockingQueue<LlmPrompt> prompts = new LinkedBlockingQueue<>();
    private final BlockingQueue<TurnMessage> answers = new LinkedBlockingQueue<>();

    @Override
    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
        prompts.add(request);
        try {
            TurnMessage answer = answers.poll(10, TimeUnit.SECONDS);
            if (answer == null) {
                throw new IllegalStateException("The test gave no answer");
            }
            return LlmAnswer.of(List.of(answer), new Usage(10, 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the test's answer", e);
        }
    }

    @Override
    public void cancel(String requestId) {
    }

    /** The next request the model got, waited for. */
    LlmPrompt nextPrompt() throws InterruptedException {
        LlmPrompt prompt = prompts.poll(10, TimeUnit.SECONDS);
        if (prompt == null) {
            throw new IllegalStateException("The model was not asked");
        }
        return prompt;
    }

    /** Whether the model is asked within a short while. */
    boolean isAskedSoon() throws InterruptedException {
        return prompts.poll(500, TimeUnit.MILLISECONDS) != null;
    }

    /** The answer to the request under way, or to the next one. */
    void answer(TurnMessage answer) {
        answers.add(answer);
    }

    /** What the user said in a request, oldest first. */
    static List<String> userTexts(LlmPrompt prompt) {
        return prompt.history().stream()
                .filter(message -> message.type() == TurnMessage.Type.USER)
                .map(TurnMessage::text)
                .toList();
    }
}
