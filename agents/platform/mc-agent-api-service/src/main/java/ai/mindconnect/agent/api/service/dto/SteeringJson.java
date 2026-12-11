package ai.mindconnect.agent.api.service.dto;

/**
 * What became of a message said into a session's running turn, as the REST API answers it.
 *
 * @param steering {@code ACCEPTED}: the turn took it; {@code TURN_NOT_RUNNING}: no turn runs and
 *                 nothing happened
 */
public record SteeringJson(String steering) {
}
