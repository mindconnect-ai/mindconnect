package ai.mindconnect.agent.ui.shared;

/** Something that keeps open pages up to date over the one live stream each page holds; attached when a page opens the stream, closed when the page lets go. */
@FunctionalInterface
public interface LiveParticipant {

    LiveSubscription attach(LiveRequest request, LivePage page);
}
