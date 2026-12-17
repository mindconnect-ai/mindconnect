package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.util.Set;

/**
 * One connection's conversation with one agent session: collects the audio of
 * an utterance and runs a {@link VoiceTurn} for it — or, while the
 * conversation's turn still runs, says it into that turn, as the typed chat
 * steers. Talking over the agent hushes its voice, not its turn; only an
 * explicit cancel or the end of the conversation stops the turn. An agent with a
 * greeting says it when the conversation opens; talking over it, or saying
 * anything, ends it. The scope and user were taken from the
 * handshake; the conversation holds one handle on its session, opened in that
 * scope, and every other piece of work runs inside that scope again, because
 * the connection's messages arrive on threads that never saw the request.
 */
public final class VoiceConversation {

    private static final Logger log = LoggerFactory.getLogger(VoiceConversation.class);

    private final VoiceContext context;
    private final Scope scope;
    private final UserId user;
    private static final Set<String> KNOWN_CLIENT_EVENTS = Set.of("playback_dropped", "playback_failed",
            "microphone_stopped", "microphone_resumed", "page_hidden", "page_visible", "utterance_dropped");

    private final VoiceOutput output;
    private final ByteArrayOutputStream utterance = new ByteArrayOutputStream();
    private final long openedAt = System.nanoTime();
    private VoiceCommand.Start start;
    private SessionId sessionId;
    private SessionHandle session;
    private volatile AgentVoiceSetting voiceSetting;
    private volatile boolean speak;
    private VoiceTurn turn;
    private Speaker greeting;
    private boolean droppingUtterance;
    private int utteranceFrames;
    private long utteranceStartedAt;
    private int turnsStarted;
    /** The turn (or greeting) whose speech the client reports on: the last one that sent any. */
    private VoiceTurnTally playing;
    /** Counts what the client sends while no turn nor greeting is there to count it. */
    private final VoiceTurnTally tallyOutsideATurn;

    public VoiceConversation(VoiceContext context, Scope scope, UserId user, VoiceOutput output) {
        this.context = context;
        this.scope = scope;
        this.user = user;
        this.output = output;
        this.tallyOutsideATurn = new VoiceTurnTally("-", output);
    }

    public synchronized void start(VoiceCommand.Start command) {
        if (sessionId != null) {
            output.send(new VoiceEvent.Error(Code.ALREADY_STARTED, "The conversation is already open"));
            return;
        }
        context.scope().runIn(scope, () -> {
            session = context.openForTalking(sessionToTalkIn(command), user);
            start = command;
            sessionId = session.sessionId();
            findVoiceSetting();
        });
        log.info("Voice conversation open: session {} for {} (speech {}, speech-to-text '{}', text-to-speech '{}',"
                        + " input format {}, language {}, first message {} characters)", sessionId, user,
                speak ? "on" : "off", voiceSetting.speechToText(), voiceSetting.textToSpeech(), command.inputFormat(),
                language(), command.message() == null ? 0 : command.message().length());
        output.send(new VoiceEvent.Ready(sessionId.value(), speak));
        if (command.message() != null && !command.message().isBlank()) {
            run(VoiceInput.ofText(command.message()));
        } else {
            greet();
        }
    }

    private void greet() {
        String text = voiceSetting.greeting();
        if (!speak || text == null) return;
        VoiceTurnTally tally = new VoiceTurnTally("greeting", output);
        Speaker greeter = new Speaker(context, sessionId, start.voice(), voiceSetting.textToSpeech(), tally);
        greeter.speakIn(scope);
        playing = tally;
        greeter.add(text);
        greeter.end();
        greeting = greeter;
        log.info("Voice conversation in session {}: speaks the agent's greeting ({} characters)", sessionId,
                text.length());
        Thread.ofVirtual().name("voice-greeting-" + sessionId.value()).start(() -> {
            try {
                greeter.send();
                log.info("Voice conversation in session {}: greeting over, {}", sessionId, tally.summary());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            synchronized (this) {
                if (greeting == greeter) greeting = null;
            }
        });
    }

    private void stopGreeting() {
        Speaker greeter = greeting;
        greeting = null;
        if (greeter == null) return;
        log.info("Voice conversation in session {}: greeting cut off", sessionId);
        greeter.cancel();
    }

    public synchronized void audio(byte[] chunk) {
        if (droppingUtterance) return;
        if (utteranceFrames++ == 0) utteranceStartedAt = System.nanoTime();
        if (utterance.size() + chunk.length > context.config().maxUtteranceBytes()) {
            log.warn("Voice conversation in session {}: utterance longer than {} bytes, dropped", sessionId,
                    context.config().maxUtteranceBytes());
            utterance.reset();
            droppingUtterance = true;
            output.send(new VoiceEvent.Error(Code.UTTERANCE_TOO_LONG, "The recording is too long for one turn"));
            return;
        }
        utterance.writeBytes(chunk);
    }

    public synchronized void endOfUtterance() {
        int frames = utteranceFrames;
        long overMillis = frames == 0 ? 0 : (System.nanoTime() - utteranceStartedAt) / 1_000_000;
        utteranceFrames = 0;
        if (droppingUtterance) {
            droppingUtterance = false;
            return;
        }
        byte[] audio = utterance.toByteArray();
        utterance.reset();
        log.info("Voice conversation in session {}: client sent audio_end, an utterance of {} bytes in {} binary"
                + " frames over {} ms", sessionId, audio.length, frames, overMillis);
        if (audio.length == 0) {
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "No audio arrived for this turn"));
            return;
        }
        run(VoiceInput.ofAudio(audio, start == null ? null : start.inputFormat()));
    }

    public synchronized void text(String text) {
        if (logs("text")) {
            log.info("Voice conversation in session {}: client sent text of {} characters", sessionId,
                    text == null ? 0 : text.length());
        }
        if (text == null || text.isBlank()) return;
        run(VoiceInput.ofText(text));
    }

    public synchronized void hush() {
        if (logs("hush")) {
            log.info("Voice conversation in session {}: client sent hush (barge-in){}", sessionId,
                    turn == null ? ", no turn to hush" : "");
        }
        stopGreeting();
        if (turn != null) turn.hush();
    }

    public synchronized void resume() {
        if (logs("resume")) {
            log.info("Voice conversation in session {}: client sent resume{}", sessionId,
                    turn == null ? ", no turn to resume" : "");
        }
        if (turn != null) turn.resume();
    }

    public synchronized void cancel() {
        log.info("Voice conversation in session {}: client sent cancel", sessionId);
        stop("client cancel");
    }

    /**
     * What the client reports of its side — playback, microphone, page — for the log; it changes nothing.
     * Playback that started or ended is only counted, for the turn's summary.
     */
    public synchronized void clientEvent(String event, Integer sequence, String reason) {
        String what = readable(event, 40);
        VoiceTurnTally tally = reportsGoTo();
        boolean firstTrouble = tally != null && tally.reported(what);
        if (what.equals("playback_started") || what.equals("playback_ended")) return;
        String line = "Voice conversation in session {} turn {}: client reports {} (sequence {}, reason {})";
        Object[] values = {sessionId, tally == null ? "-" : tally.label(), what, sequence, readable(reason, 80)};
        if (firstTrouble) {
            log.warn(line, values);
        } else if (logs("client_event " + (KNOWN_CLIENT_EVENTS.contains(what) ? what : "other"))) {
            log.info(line, values);
        }
    }

    /**
     * Whether a message of this kind from the client is told in a line of its own: the first few of each
     * kind in a turn are, the rest only counted for the turn's summary, so a client cannot flood the log.
     */
    private boolean logs(String kind) {
        VoiceTurnTally tally = turn != null ? turn.tally() : playing != null ? playing : tallyOutsideATurn;
        return tally.logsClientMessage(kind);
    }

    private VoiceTurnTally reportsGoTo() {
        VoiceTurnTally current = turn == null ? null : turn.tally();
        if (current != null && current != playing && current.sentencesSpoken() > 0) {
            tellReportedLate();
            playing = current;
        }
        return playing != null ? playing : current;
    }

    /** What the client reported on the speech of a turn after the turn had ended, in one line. */
    private void tellReportedLate() {
        String late = playing == null ? null : playing.reportedLate();
        if (late != null) {
            log.info("Voice conversation in session {} turn {}: after it ended, the client reported {}", sessionId,
                    playing.label(), late);
        }
    }

    private static String readable(String fromClient, int longest) {
        if (fromClient == null) return null;
        String kept = fromClient.replaceAll("[^A-Za-z0-9_.:-]", "?");
        return kept.length() <= longest ? kept : kept.substring(0, longest) + "…";
    }

    /**
     * @param code    the close code of the connection
     * @param reason  the close reason, as the client may have set it, or {@code null}
     * @param saidBye why the client said bye, or {@code null} for a connection closed without one
     */
    public synchronized void close(int code, String reason, String saidBye) {
        String why = "code " + code + (reason == null || reason.isBlank() ? "" : " " + readable(reason, 80))
                + (saidBye == null ? ", without a bye" : ", the client said bye: " + readable(saidBye, 80));
        VoiceTurn running = turn;
        log.info("Voice conversation closed: session {} for {} after {} s ({}){}", sessionId, user,
                (System.nanoTime() - openedAt) / 1_000_000_000L, why,
                running != null && running.unfinished() ? ", its running turn is cancelled" : "");
        stop("conversation closed, " + why);
        tellReportedLate();
        String outside = tallyOutsideATurn.reportedLate();
        if (outside != null) {
            log.info("Voice conversation in session {}: outside a turn the client sent {}", sessionId, outside);
        }
        if (session != null) session.close();
    }

    private void stop(String why) {
        stopGreeting();
        cancelTurn(why);
        utterance.reset();
        droppingUtterance = false;
        utteranceFrames = 0;
    }

    private void run(VoiceInput input) {
        if (sessionId == null) {
            output.send(new VoiceEvent.Error(Code.NOT_STARTED, "Send a start message first"));
            return;
        }
        stopGreeting();
        context.scope().runIn(scope, () ->
                context.openForTalking(sessionId, user));
        VoiceTurn running = turn;
        if (running != null && running.asking().isPresent()) {
            log.info("Voice conversation in session {} turn {}: what was said goes to its question as the answer",
                    sessionId, running.label());
            Thread.ofVirtual().name("voice-answer-" + sessionId.value())
                    .start(() -> context.scope().runIn(scope, () -> answer(running, input)));
            return;
        }
        if (running != null && running.running()) {
            log.info("Voice conversation in session {} turn {}: what was said steers the running turn", sessionId,
                    running.label());
            Thread.ofVirtual().name("voice-steer-" + sessionId.value())
                    .start(() -> context.scope().runIn(scope, () -> steer(running, input)));
            return;
        }
        startTurn(input);
    }

    private void steer(VoiceTurn running, VoiceInput input) {
        String text = heard(input, running.label());
        if (text == null) {
            running.resume();
            return;
        }
        Steering steering = running.steer(text);
        log.info("Voice conversation in session {} turn {}: steering {}", sessionId, running.label(), steering);
        if (steering == Steering.ACCEPTED) {
            output.send(new VoiceEvent.Steered());
            return;
        }
        synchronized (this) {
            if (turn == running) startTurn(VoiceInput.ofText(text));
        }
    }

    private void answer(VoiceTurn waiting, VoiceInput input) {
        String text = heard(input, waiting.label());
        if (text == null) return;
        Interruption question = waiting.asking().orElseThrow();
        InterruptionAnswer answer = waiting.answering().answer(question, text);
        if (answer == null && stillOpen(question)) {
            log.info("Voice conversation in session {} turn {}: the answer was not understood, the question is"
                    + " asked again", sessionId, waiting.label());
            try {
                waiting.say(waiting.answering().notUnderstood());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        synchronized (this) {
            if (turn != waiting) {
                run(VoiceInput.ofText(text));
            } else if (answer == null) {
                startTurn(VoiceInput.ofText(text));
            } else {
                turn = null;
                startTurn(VoiceInput.ofAnswer(text, waiting.turnId(), answer));
            }
        }
    }

    private boolean stillOpen(Interruption question) {
        return session.getOpenInterruptions().stream().anyMatch(open -> open.id().equals(question.id()));
    }

    /** @param turnLabel the turn what was said goes into, for the log */
    private String heard(VoiceInput input, String turnLabel) {
        String text;
        try {
            text = input.transcribed(context, sessionId, turnLabel, language(), voiceSetting.speechToText());
        } catch (RuntimeException e) {
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Could not transcribe: " + e.getMessage()));
            return null;
        }
        if (text == null || text.isBlank()) {
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Nothing was heard in the recording"));
            return null;
        }
        if (input.text() == null) output.send(new VoiceEvent.Transcript(text.strip()));
        return text.strip();
    }

    private String language() {
        return start.language() != null ? start.language() : context.config().language();
    }

    private void startTurn(VoiceInput input) {
        String label = "#" + ++turnsStarted;
        if (turn != null && turn.unfinished()) {
            log.info("Voice conversation in session {}: turn {} replaces turn {}, which is still running", sessionId,
                    label, turn.label());
        }
        cancelTurn("replaced by turn " + label);
        tellReportedLate();
        context.scope().runIn(scope, this::findVoiceSetting);
        VoiceTurn next = new VoiceTurn(context, session, input, language(), start.voice(),
                speak ? voiceSetting : voiceSetting.withTextToSpeech(null), new VoiceTurnTally(label, output));
        turn = next;
        Thread.ofVirtual().name("voice-turn-" + sessionId.value()).start(() -> context.scope().runIn(scope, next));
    }

    private void findVoiceSetting() {
        voiceSetting = context.voiceSetting(sessionId);
        speak = context.llmConfigRepository().findResolvedByName(voiceSetting.textToSpeech()).isPresent();
    }

    private void cancelTurn(String why) {
        VoiceTurn running = turn;
        if (running != null) running.cancel(why);
        turn = null;
    }

    private SessionId sessionToTalkIn(VoiceCommand.Start command) {
        if (command.sessionId() != null && !command.sessionId().isBlank()) {
            return SessionId.of(command.sessionId());
        }
        if (command.agentId() == null || command.agentId().isBlank()) {
            throw new IllegalArgumentException("Name an agentId or a sessionId to continue");
        }
        ManagementRuntime management = context.runtime();
        AgentId agentId = AgentId.of(command.agentId());
        ManagedAgent agent = management.agentManagement().findAgentById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentId.value()));
        return management.sessionManagement().createSession(agent.sessionSpec(user)).id();
    }
}
