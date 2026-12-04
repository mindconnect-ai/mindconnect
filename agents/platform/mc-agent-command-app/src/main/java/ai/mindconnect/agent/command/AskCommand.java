package ai.mindconnect.agent.command;

import java.util.Optional;

import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * {@code mc ask <session> <text>}: a turn in the session, run until it has ended or waits for an
 * approval or an answer, and then until the work it left running in the session tree rests
 * ({@link TurnFollower}). A session whose turn waits already is answered first: a new turn would
 * queue behind it and the call would never return. The turn runs on the session's agent: a stored agent
 * as it was when the session was opened, an agent file as it reads now ({@link LocalAgentResolver#current}).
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
        context.turnService().findUnfinishedTurn(session.id()).filter(Turn::waitsForAnswer).ifPresent(waiting -> {
            throw CommandException.of(ExitCode.WRONG_CALL, "A turn of session " + sessionId
                    + " waits for an answer: answer it with mc resume, or end it with mc cancel (mc pending lists it)");
        });
        SessionManagement sessionManagement = context.runtime().sessionManagement();
        context.agents().current(session).filter(current -> !current.equals(session.agent()))
                .ifPresent(current -> sessionManagement.changeAgent(session.id(), current));
        return new TurnFollower(context, session).follow(() -> Optional.of(context.runtime().sessionRuntime()
                .turnService().submit(TurnRequest.text(session.id(), text), TurnListener.NOBODY)));
    }
}
