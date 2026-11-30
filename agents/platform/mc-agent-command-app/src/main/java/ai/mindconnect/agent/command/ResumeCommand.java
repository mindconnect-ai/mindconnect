package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;

/**
 * {@code mc resume <session> --approve ID [--always] | --reject ID WHY | --answer ID TEXT ...}:
 * answers what the session's unfinished turn waits for and runs it on as {@code mc ask} does. An
 * answer to a sub-agent's question goes to the session's turn, which hands it down; one to a
 * sub-agent running in the background, which no turn of the session waits for, goes to that
 * sub-agent's turn.
 */
record ResumeCommand(String sessionId, List<InterruptionAnswer> answers) implements Command {

    static ResumeCommand read(Arguments arguments) {
        String sessionId = arguments.next("session id");
        List<InterruptionAnswer> answers = new ArrayList<>();
        while (arguments.hasNext()) {
            String word = arguments.next("option");
            switch (word) {
                case "--approve" -> {
                    String id = arguments.next("interruption id after --approve");
                    answers.add(arguments.nextIs("--always") ? InterruptionAnswer.approveAlways(id)
                            : InterruptionAnswer.approve(id));
                }
                case "--reject" -> answers.add(InterruptionAnswer.reject(arguments.next("interruption id after --reject"),
                        arguments.next("reason after --reject ID")));
                case "--answer" -> answers.add(InterruptionAnswer.text(arguments.next("interruption id after --answer"),
                        arguments.next("text after --answer ID")));
                default -> throw Arguments.unknown(word);
            }
        }
        if (answers.isEmpty()) {
            throw CommandException.wrongCall("resume needs at least one --approve, --reject or --answer");
        }
        return new ResumeCommand(sessionId, answers);
    }

    @Override
    public boolean runsTurn() {
        return true;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionRuntime sessions = context.runtime().sessionRuntime();
        Session session = context.session(sessionId);
        Map<String, Interruption> open = sessions.turnService().openInterruptions(session.id()).stream()
                .collect(Collectors.toMap(Interruption::id, Function.identity(), (first, same) -> first));
        for (InterruptionAnswer answer : answers) {
            if (!open.containsKey(answer.interruptionId())) {
                throw CommandException.of(ExitCode.NOT_FOUND, "Session " + sessionId + " has no open interruption "
                        + answer.interruptionId());
            }
        }
        Optional<Turn> unfinished = sessions.unfinishedTurn(session);
        Map<String, List<InterruptionAnswer>> byTurn = new LinkedHashMap<>();
        for (InterruptionAnswer answer : answers) {
            Interruption asked = open.get(answer.interruptionId());
            String turnId = unfinished.filter(turn -> turn.interruptions().contains(asked))
                    .map(turn -> turn.id().value()).orElse(asked.turnId());
            byTurn.computeIfAbsent(turnId, any -> new ArrayList<>()).add(answer);
        }
        // The session's own turn is the one the call follows; a background sub-agent's goes on by itself.
        String followed = unfinished.map(turn -> turn.id().value()).filter(byTurn::containsKey)
                .orElse(byTurn.keySet().iterator().next());
        byTurn.forEach((turnId, given) -> {
            if (!turnId.equals(followed)) {
                sessions.turnService().resume(TurnId.of(turnId), given);
            }
        });
        TextStream stream = new TextStream(context.out(), !context.json());
        Turn turn = sessions.turnService().find(TurnId.of(followed)).orElseThrow();
        return TurnResult.of(sessions.resume(turn, byTurn.get(followed), stream)).result(stream.streamed());
    }
}
