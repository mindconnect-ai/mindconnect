package ai.mindconnect.agent.api.service.subagent;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.Interruption;

/**
 * A test of a sub-agent as the API answers it: {@code outcome} answered, asked or failed, the answer or the
 * reason of a failure as {@code text}, and what the agent {@code asked} where it stopped to ask.
 */
public record SubAgentTestView(String outcome, String text, List<Asked> asked, long durationMillis) {

    /** What the agent waits for: a {@code question} to the user, or leave to run {@code toolName} with {@code arguments}. */
    public record Asked(String kind, String toolName, Map<String, Object> arguments, String question) {

        static Asked of(Interruption interruption) {
            return new Asked(interruption.kind(), interruption.call().toolName(), interruption.runsWith(),
                    interruption.question().orElse(null));
        }
    }

    static SubAgentTestView of(SubAgentTestResult result) {
        return new SubAgentTestView(result.outcome().name().toLowerCase(Locale.ROOT), result.text(),
                result.questions().stream().map(Asked::of).toList(), result.durationMillis());
    }
}
