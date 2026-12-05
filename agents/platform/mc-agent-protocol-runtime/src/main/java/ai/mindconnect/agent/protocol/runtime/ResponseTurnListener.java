package ai.mindconnect.agent.protocol.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Fills a response from the turn that answers it, until the response is settled: its turn has
 * ended, or stands still to ask — for its own questions and those of the sub-agents it waits for,
 * not for what a sub-agent in the background asked meanwhile. Past that standstill the turn is
 * another response's, which an answer sets going, so the listener lets go there.
 */
final class ResponseTurnListener implements TurnListener {

    private final ResponseAssembler assembler;
    private final CompletableFuture<Void> settled = new CompletableFuture<>();
    private volatile TurnId turnId;
    private volatile Subscription place;

    ResponseTurnListener(ResponseAssembler assembler) {
        this.assembler = assembler;
    }

    @Override
    public void listening(TurnId turnId, Subscription place) {
        this.turnId = turnId;
        this.place = place;
    }

    /** Hears the turn no more: its answer was not delivered, so nothing goes on to hear. */
    void letGo() {
        place.close();
    }

    /** What the turn, or a turn of an agent it called, reports. */
    @Override
    public void event(TurnEvent event) {
        if (settled.isDone()) {
            return;
        }
        if (event.turnId().filter(turnId::equals).isPresent()) {
            assembler.accept(event);
            return;
        }
        // Of a called agent's turn only that it runs and how it ended: the rest is its own business.
        switch (event.event()) {
            case SessionStreamEvent.SubAgentStarted started -> assembler.subAgentStarted(event.turnId().orElseThrow().value(),
                    started.agentName(), event.sessionId().value());
            case SessionStreamEvent.SubAgentDone ended ->
                    assembler.subAgentEnded(event.turnId().orElseThrow().value(), ended.text());
            default -> { }
        }
    }

    /** Of a called agent's turn nothing is shown as it is written. */
    @Override
    public void delta(TurnDelta delta) {
        if (!settled.isDone() && delta.turnId().equals(turnId)) {
            assembler.accept(delta);
        }
    }

    @Override
    public void waiting(Turn turn) {
        if (!settled.isDone()) {
            // Read from the turn its stop carried, not from the requests heard on the way.
            assembler.waitingForAnswer(turn.interruptions().stream()
                    .map(ResponseTurnListener::toInterruptionRequest).toList());
            ended(turn);
        }
    }

    @Override
    public void ended(Turn turn) {
        place.close();
        settled.complete(null);
    }

    /** Blocks until the response is settled: its outcome is in the assembler then. */
    void awaitSettled() {
        settled.join();
    }

    /**
     * The question a tool call waits on, as the item a client answers: its kind, the call, and what
     * whoever answers needs to know — the arguments a tool runs with, the question to the user.
     */
    private static ConversationItem.InterruptionRequest toInterruptionRequest(Interruption open) {
        Map<String, Object> payload = new LinkedHashMap<>(open.details());
        payload.put("callId", open.id());
        payload.put("name", open.call().toolName());
        payload.put("arguments", open.runsWith());
        return new ConversationItem.InterruptionRequest(open.id(), open.kind(), payload, null);
    }
}
