package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.port.in.TurnService;

/**
 * {@code mc resume <session> --approve ID [--always] | --reject ID WHY | --answer ID TEXT ...}:
 * answers what waits in the session tree and follows the work on as {@code mc ask} does. The
 * answers to one turn go to it together: a turn that is answered goes on at once, and what else it
 * asked is no longer open to a second answer. Each goes to the turn that asked — a sub-agent's,
 * also one in the background; a turn of the session that waits for that sub-agent goes on once it
 * has ended. Unknown ids are refused before anything is delivered.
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
        TurnService turns = context.runtime().sessionRuntime().turnService();
        Session session = context.session(sessionId);
        Map<String, Interruption> open = turns.openInterruptions(session.id()).stream()
                .collect(Collectors.toMap(Interruption::id, Function.identity(), (first, same) -> first));
        Map<String, List<InterruptionAnswer>> byTurn = new LinkedHashMap<>();
        for (InterruptionAnswer answer : answers) {
            Interruption asked = open.get(answer.interruptionId());
            if (asked == null) {
                throw CommandException.of(ExitCode.NOT_FOUND, "Session " + sessionId + " has no open interruption "
                        + answer.interruptionId());
            }
            byTurn.computeIfAbsent(asked.turnId(), any -> new ArrayList<>()).add(answer);
        }
        return new TurnFollower(context, session).follow(() -> {
            byTurn.forEach((turnId, given) -> turns.resume(TurnId.of(turnId), given));
            return turns.runningTurn(session.id()).map(Turn::id);
        });
    }
}
