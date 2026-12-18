package ai.mindconnect.agent.api.service.stream;

/** What a {@link StreamFrame} carries, named by its {@code type}. */
public sealed interface StreamEvent permits TurnFrame, IncompleteFrame, AttachedFrame {

    String type();
}
