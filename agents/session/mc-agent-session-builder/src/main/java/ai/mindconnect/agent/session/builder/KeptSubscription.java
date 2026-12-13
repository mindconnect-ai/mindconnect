package ai.mindconnect.agent.session.builder;

import java.util.function.Consumer;

import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * A listener's place as a {@link RuntimeSessionHandle} keeps it and hands it out: closed by its caller
 * or with the handle, it closes the place the service gave once; let go of by the service, as at the
 * end of a turn ({@link #release}), it closes nothing. Either way the handle is told once, so it keeps
 * nothing for a listener that is gone.
 */
final class KeptSubscription implements Subscription {

    private final Consumer<KeptSubscription> released;
    /** The place the service gave; {@code null} until it is given. */
    private Subscription place;
    private boolean closed;
    private boolean letGoByService;

    /** @param released told once the subscription is closed or let go of: how the handle forgets it */
    KeptSubscription(Consumer<KeptSubscription> released) {
        this.released = released;
    }

    /** The place the service gave, once it listens; closed at once when this was closed meanwhile. */
    void placed(Subscription given) {
        boolean closeNow;
        synchronized (this) {
            place = given;
            closeNow = closed && !letGoByService;
        }
        if (closeNow) {
            given.close();
        }
    }

    @Override
    public void close() {
        Subscription toClose;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            toClose = place;
        }
        released.accept(this);
        if (toClose != null) {
            toClose.close();
        }
    }

    /** The service let go of the listener itself, as at the end of its turn: nothing more to close. */
    void release() {
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            letGoByService = true;
        }
        released.accept(this);
    }
}
