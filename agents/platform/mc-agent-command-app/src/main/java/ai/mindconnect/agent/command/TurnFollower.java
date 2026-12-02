package ai.mindconnect.agent.command;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * Follows what {@code mc ask} or {@code mc resume} set going in a session: the session's turn until
 * it stops, then the work it left running — a sub-agent in the background, the turns of the
 * session its report opens — until the session tree rests: nothing in it works any more, or what
 * is left waits for an answer. The process must not end before, since what still works in it
 * would be cut off. {@code --background-wait} limits the second wait; the turn itself is waited for
 * as long as it takes.
 */
final class TurnFollower {

    private final CommandContext context;
    private final Session session;

    TurnFollower(CommandContext context, Session session) {
        this.context = context;
        this.session = session;
    }

    /**
     * @param starting sets the work going and returns the session's turn to follow first; empty when
     *                 none of the session's own turns is underway — an answer to a sub-agent in the
     *                 background, which goes on by itself
     */
    CommandResult follow(Supplier<Optional<TurnId>> starting) {
        SessionRuntime runtime = context.runtime().sessionRuntime();
        TurnService turnService = runtime.turnService();
        TextStream stream = new TextStream(session.id(), context.out(), !context.json());
        int said = runtime.messages(session.id()).size();
        try (Subscription following = runtime.sessionService().subscribe(session.id(), stream)) {
            Optional<TurnId> first = starting.get();
            first.ifPresent(turnId -> {
                try (TurnFollow follow = turnService.follow(turnId, event -> { })) {
                    follow.standstill().join();
                }
            });
            SessionStatus rest = context.backgroundWait() == null ? turnService.whenIdle(session.id()).join()
                    : runtime.awaitIdle(session.id(), context.backgroundWait());
            List<Turn> ran = turnsSince(said, first);
            ran.stream().filter(turn -> turn.status().isFinal()).forEach(turn -> stream.awaitEnd(turn.id()));
            List<TurnSummary> summaries = ran.stream()
                    .map(turn -> TurnSummary.of(turn, turnService.messages(session.id(), turn.id()))).toList();
            return TurnResult.of(session.id().value(), first.map(TurnId::value).orElse(null), summaries, rest,
                    turnService.openInterruptions(session.id())).result(stream);
        }
    }

    /**
     * The session's turns that ran in this call, in the order they wrote into the session after its
     * first {@code said} messages, the one followed first among them, also where it wrote nothing.
     * Read from the messages, which each name their turn, and not from the events, which arrive a
     * little late; a turn of a background report may have run before the one the call started.
     */
    private List<Turn> turnsSince(int said, Optional<TurnId> first) {
        List<TurnMessage> messages = context.runtime().sessionRuntime().messages(session.id());
        Set<TurnId> ran = new LinkedHashSet<>();
        messages.subList(Math.min(said, messages.size()), messages.size()).stream()
                .map(TurnMessage::turnId).filter(Objects::nonNull).map(TurnId::of).forEach(ran::add);
        TurnService turnService = context.runtime().sessionRuntime().turnService();
        return Stream.concat(first.filter(turnId -> !ran.contains(turnId)).stream(), ran.stream())
                .map(turnService::find).flatMap(Optional::stream).toList();
    }
}
