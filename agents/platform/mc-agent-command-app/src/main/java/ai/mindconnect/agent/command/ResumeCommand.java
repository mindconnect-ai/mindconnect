package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * {@code mc resume <session> --approve ID [--always] | --reject ID WHY | --answer ID TEXT ...}:
 * answers what waits in the session tree and follows the work on as {@code mc ask} does. The
 * runtime takes the answers to one turn to it together and finds the turn that waits for each — a
 * sub-agent's, also one in the background ({@link TurnService#submitResume}). Each answer that is
 * not delivered is said once the work rests: one nothing waits for any more — answered before, or
 * never asked — with {@link ExitCode#NOT_FOUND}, one of another kind than its question, which stays
 * open, with {@link ExitCode#WRONG_CALL}.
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
                    answers.add(arguments.nextIs("--always") ? InterruptionAnswer.approveForSession(id)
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
        TurnService turnService = context.turnService();
        Session session = context.session(sessionId);
        List<NotDelivered> refused = new ArrayList<>();
        CommandResult result = new TurnFollower(context, session).follow(() -> {
            refused.addAll(turnService.submitResume(session.id(), answers).notDelivered());
            return turnService.findUnfinishedTurn(session.id()).map(Turn::id);
        });
        if (refused.isEmpty()) {
            return result;
        }
        boolean wrongKind = refused.stream().anyMatch(each -> each.reason() == Reason.WRONG_KIND);
        return result.withProblem(wrongKind ? ExitCode.WRONG_CALL : ExitCode.NOT_FOUND,
                refused.stream().map(ResumeCommand::why).collect(Collectors.joining("; ")));
    }

    /** Why an answer was not delivered, and for one of the wrong kind how to answer instead. */
    private static String why(NotDelivered refused) {
        String id = refused.answer().interruptionId();
        return switch (refused.reason()) {
            case NOT_WAITING -> "Not delivered, nothing waits for an answer to " + id;
            case WRONG_KIND -> "Interruption " + id + " asks for " + (refused.answer().decidesApproval()
                    ? "a reply: answer it with --answer" : "an approval: answer it with --approve or --reject");
        };
    }
}
