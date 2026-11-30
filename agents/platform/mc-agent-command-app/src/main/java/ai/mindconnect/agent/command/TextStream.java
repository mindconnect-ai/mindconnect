package ai.mindconnect.agent.command;

import java.io.PrintStream;

import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/** Prints the turn's answer to stdout while it is written, in text mode; in JSON mode the answer comes at the end. */
final class TextStream implements TurnEventListener {

    private final PrintStream out;
    private final boolean printing;
    private volatile boolean streamed;

    TextStream(PrintStream out, boolean printing) {
        this.out = out;
        this.printing = printing;
    }

    @Override
    public void onEvent(TurnStreamEvent event) {
        if (printing && event instanceof TurnStreamEvent.TextDelta delta) {
            out.print(delta.text());
            out.flush();
            streamed = true;
        }
    }

    /** Whether any of the answer was printed: a model that does not stream has printed nothing. */
    boolean streamed() {
        return streamed;
    }
}
