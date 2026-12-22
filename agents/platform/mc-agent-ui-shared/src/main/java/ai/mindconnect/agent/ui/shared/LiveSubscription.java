package ai.mindconnect.agent.ui.shared;

/** What a watcher or a participant of a live stream holds until it stops listening. */
@FunctionalInterface
public interface LiveSubscription extends AutoCloseable {

    LiveSubscription NONE = () -> { };

    @Override
    void close();
}
