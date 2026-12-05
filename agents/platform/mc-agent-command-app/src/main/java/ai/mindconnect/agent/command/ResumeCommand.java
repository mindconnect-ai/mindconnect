package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * {@code mc resume <session> --approve ID [--always] | --reject ID WHY | --answer ID TEXT ...}:
 * answers what waits in the session tree and follows the work on as {@code mc ask} does. The
 * runtime takes the answers to one turn to it together and finds the turn that waits for each — a
 * sub-agent's, also one in the background ({@link TurnService#submitResume}). An id nothing waits
 * under and an answer of another kind than its question are refused before anything is delivered; an
 * answer somebody else's came before is said once the work rests, with {@link ExitCode#NOT_FOUND}.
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
        // TurnService.submitResume delivers what it can match and reports the rest: checked first, one
        // answer that does not fit delivers nothing.
        List<Interruption> open = turnService.getOpenInterruptions(session.id());
        answers.forEach(answer -> requireFitting(answer, open));
        List<InterruptionAnswer> late = new ArrayList<>();
        CommandResult result = new TurnFollower(context, session).follow(() -> {
            late.addAll(turnService.submitResume(session.id(), answers).notDelivered());
            return turnService.findUnfinishedTurn(session.id()).map(Turn::id);
        });
        return late.isEmpty() ? result : result.withProblem(ExitCode.NOT_FOUND, "Not delivered, answered before: "
                + late.stream().map(InterruptionAnswer::interruptionId).collect(Collectors.joining(", ")));
    }

    /** @throws CommandException if nothing open has the answer's id, or what has it asks for another kind of answer */
    private void requireFitting(InterruptionAnswer answer, List<Interruption> open) {
        Interruption asked = open.stream().filter(each -> each.id().equals(answer.interruptionId())).findFirst()
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "Session " + sessionId
                        + " has no open interruption " + answer.interruptionId()));
        boolean approval = asked.toolApproval().isPresent();
        if (approval != answer.decidesApproval()) {
            throw CommandException.of(ExitCode.WRONG_CALL, "Interruption " + asked.id() + " asks for "
                    + (approval ? "an approval: answer it with --approve or --reject" : "a reply: answer it with --answer"));
        }
    }
}
