package ai.mindconnect.agent.api.service;

import java.util.List;

/**
 * The body of every list the REST API answers with: an object and not a bare array, so a list can
 * page later without breaking its clients.
 *
 * @param data    the entries
 * @param hasMore whether there are more than {@code data} holds; {@code false} where an endpoint
 *                answers with everything
 */
public record ApiList<T>(List<T> data, boolean hasMore) {

    /** Every entry there is. */
    public static <T> ApiList<T> of(List<T> data) {
        return new ApiList<>(List.copyOf(data), false);
    }
}
