package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Speaks a turn's sentences in order while synthesizing ahead: a sentence's speech is asked for as soon
 * as it is cut, at most {@link #AHEAD} at once, so the next one is ready when the one before has gone
 * out. Sentences are added on the frames' thread, which never waits for a speech call; the turn's own
 * thread sends them, each speech event with its audio, in the order they were added. A hush drops
 * what is still to come and adds nothing until the speaker resumes.
 */
final class Speaker {

    private static final Logger log = LoggerFactory.getLogger(Speaker.class);
    /** At most this many speech calls of a turn run at once. */
    static final int AHEAD = 3;
    /** Put into the queue once the turn is done; the sending stops there. */
    private static final Sentence END = new Sentence("", new CompletableFuture<>(), -1);

    /** A sentence to be spoken and its speech, once it is there; of the hushes so far, the how-manieth. */
    private record Sentence(String text, CompletableFuture<LlmSpeechResult> speech, int hushes) {}

    private final VoiceContext context;
    private final SessionId sessionId;
    private final String voice;
    private final String textToSpeechConfig;
    private final VoiceOutput output;
    private final BlockingQueue<Sentence> inOrder = new LinkedBlockingQueue<>();
    private final Deque<Sentence> notAsked = new ArrayDeque<>();
    private final Set<Thread> asking = new HashSet<>();
    /** The turn's scope, which the speech calls run in on their own threads; set before the first sentence. */
    private volatile Scope scope;
    private volatile boolean cancelled;
    private volatile boolean hushed;
    /** How often it was hushed: a sentence added before the last hush is not sent. */
    private volatile int hushes;
    private int seq;

    /** @param textToSpeechConfig the LLM config (or alias) that speaks the sentences */
    Speaker(VoiceContext context, SessionId sessionId, String voice, String textToSpeechConfig, VoiceOutput output) {
        this.context = context;
        this.sessionId = sessionId;
        this.voice = voice;
        this.textToSpeechConfig = textToSpeechConfig;
        this.output = output;
    }

    /** The scope the speech calls run in: the turn's. Called on the turn's thread before it starts. */
    void speakIn(Scope turnScope) {
        scope = turnScope;
    }

    /** Adds a sentence and asks for its speech if fewer than {@link #AHEAD} calls run. Never waits. */
    synchronized void add(String sentence) {
        String text = SpokenTextFilter.spoken(sentence);
        if (cancelled || hushed || text.isEmpty()) return;
        Sentence next = new Sentence(text, new CompletableFuture<>(), hushes);
        inOrder.add(next);
        notAsked.add(next);
        askWhatFits();
    }

    /** No more sentences: the sending ends after the last one added. */
    void end() {
        inOrder.add(END);
    }

    /** Drops what is still to come: nothing added so far is sent, and nothing more is added until {@link #resume}. */
    synchronized void hush() {
        hushed = true;
        hushes++;
        notAsked.forEach(sentence -> sentence.speech().cancel(true));
        notAsked.clear();
        asking.forEach(Thread::interrupt);
    }

    /** Takes sentences again after a {@link #hush}. */
    synchronized void resume() {
        hushed = false;
    }

    boolean hushed() {
        return hushed;
    }

    /** Stops: nothing more is sent, sentences not yet asked for are not, and the running calls are interrupted. */
    synchronized void cancel() {
        cancelled = true;
        notAsked.clear();
        asking.forEach(Thread::interrupt);
        inOrder.add(END);
    }

    /** Sends the sentences in order as their speech comes, until the end or a cancel. On the turn's thread. */
    void send() throws InterruptedException {
        for (Sentence sentence = inOrder.take(); sentence != END && !cancelled; sentence = inOrder.take()) {
            sendOne(sentence);
        }
    }

    /** Sends one sentence's speech; one that could not be spoken is told as such, and the turn goes on. */
    private void sendOne(Sentence sentence) throws InterruptedException {
        if (sentence.hushes() != hushes) return;
        LlmSpeechResult speech;
        try {
            speech = sentence.speech().get();
        } catch (CancellationException e) {
            return;
        } catch (ExecutionException e) {
            if (cancelled || sentence.hushes() != hushes) return;
            Throwable cause = e.getCause();
            log.warn("Could not speak a sentence in session {}: {}", sessionId, cause.getMessage(), cause);
            output.send(new VoiceEvent.Error(Code.SPEECH_FAILED,
                    "Could not speak \"" + sentence.text() + "\": " + cause.getMessage()));
            return;
        }
        if (cancelled || sentence.hushes() != hushes) return;
        output.send(new VoiceEvent.Speech(++seq, sentence.text(), speech.contentType()));
        output.sendAudio(speech.audio());
    }

    /** Starts calls for the sentences not yet asked for, while fewer than {@link #AHEAD} run. Under the lock. */
    private void askWhatFits() {
        while (!cancelled && asking.size() < AHEAD && !notAsked.isEmpty()) {
            Sentence sentence = notAsked.poll();
            asking.add(Thread.ofVirtual().name("voice-speech-" + sessionId.value()).start(() -> ask(sentence)));
        }
    }

    private void ask(Sentence sentence) {
        try {
            sentence.speech().complete(context.scope().callIn(scope, () -> context.speech().synthesize(
                    new LlmSpeechGatewayRequest(textToSpeechConfig, sentence.text(), voice, null))));
        } catch (Exception | Error e) {
            sentence.speech().completeExceptionally(e);
        } finally {
            synchronized (this) {
                asking.remove(Thread.currentThread());
                askWhatFits();
            }
        }
    }
}
