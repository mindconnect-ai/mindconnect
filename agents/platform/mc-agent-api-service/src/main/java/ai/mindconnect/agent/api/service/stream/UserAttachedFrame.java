package ai.mindconnect.agent.api.service.stream;

/**
 * The first frame of every user stream ({@code GET /api/users/{userId}/stream}): the stream is attached, and tells
 * what changes from now on, each as a {@link ai.mindconnect.agent.management.domain.ManagedSessionEvent}.
 */
public record UserAttachedFrame(String type) {

    public static UserAttachedFrame now() {
        return new UserAttachedFrame("attached");
    }
}
