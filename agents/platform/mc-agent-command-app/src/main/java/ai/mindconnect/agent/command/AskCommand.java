package ai.mindconnect.agent.command;

import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;

/**
 * {@code mc ask <session> <text>}: a turn in the session, run until it has ended or waits for an
 * approval or an answer. A session whose turn waits already is answered first: a new turn would
 * queue behind it and the call would never return.
 */
record AskCommand(String sessionId, String text) implements Command {

    static AskCommand read(Arguments arguments) {
        AskCommand command = new AskCommand(arguments.next("session id"), arguments.next("text"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public boolean runsTurn() {
        return true;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        Session session = context.session(sessionId);
        context.runtime().sessionRuntime().unfinishedTurn(session).filter(Turn::waitsForAnswer).ifPresent(waiting -> {
            throw CommandException.of(ExitCode.WRONG_CALL, "A turn of session " + sessionId
                    + " waits for an answer: answer it with mc resume, or end it with mc cancel (mc pending lists it)");
        });
        TextStream stream = new TextStream(context.out(), !context.json());
        Turn turn = context.runtime().sessionRuntime().start(session, text, stream);
        return TurnResult.of(turn).result(stream.streamed());
    }
}
