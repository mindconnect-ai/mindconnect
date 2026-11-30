package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.TurnService;

/**
 * {@code mc resume <session> --approve ID [--always] | --reject ID WHY | --answer ID TEXT ...}:
 * answers what waits in the session tree and follows the work on as {@code mc ask} does. The
 * runtime takes the answers to one turn to it together and finds the turn that waits for each — a
 * sub-agent's, also one in the background ({@link TurnService#answer}). Unknown ids are refused
 * before anything is delivered.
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
        // TurnService.answer delivers what it can match and reports the rest: checked first, an
        // unknown id delivers nothing.
        Set<String> open = turns.openInterruptions(session.id()).stream().map(Interruption::id)
                .collect(Collectors.toSet());
        answers.stream().map(InterruptionAnswer::interruptionId).filter(id -> !open.contains(id)).findFirst()
                .ifPresent(unknown -> {
                    throw CommandException.of(ExitCode.NOT_FOUND, "Session " + sessionId
                            + " has no open interruption " + unknown);
                });
        return new TurnFollower(context, session).follow(() -> {
            turns.answer(session.id(), answers);
            return turns.runningTurn(session.id()).map(Turn::id);
        });
    }
}
