package ai.mindconnect.agent.api.service.namespace;

import java.time.Instant;

/**
 * A namespace the caller may work in, as the API answers it: the caller's {@code role} in it ({@code creator},
 * {@code admin}, {@code user}, or {@code everyone} for the default namespace where it is open to every signed-in
 * user), how many members it lists ({@code null} where it lists nobody), whether it is the one this request works
 * in ({@code current}) and the one a request works in that names none ({@code selected}).
 */
public record NamespaceView(String id, String name, String role, Integer members, Instant createdAt,
                            boolean current, boolean selected) {
}
