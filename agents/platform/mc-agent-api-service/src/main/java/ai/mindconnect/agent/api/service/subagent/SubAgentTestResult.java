package ai.mindconnect.agent.api.service.subagent;

import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;

/**
 * How a test of a sub-agent ended: it {@code ANSWERED} with {@code text}, it {@code ASKED} the {@code questions}
 * a test cannot answer, or it {@code FAILED} with the reason as {@code text}.
 */
public record SubAgentTestResult(Outcome outcome, String text, List<Interruption> questions, long durationMillis) {

    public enum Outcome { ANSWERED, ASKED, FAILED }

    public static SubAgentTestResult answered(String text, long durationMillis) {
        return new SubAgentTestResult(Outcome.ANSWERED, text, List.of(), durationMillis);
    }

    public static SubAgentTestResult asked(List<Interruption> questions, long durationMillis) {
        return new SubAgentTestResult(Outcome.ASKED, null, List.copyOf(questions), durationMillis);
    }

    public static SubAgentTestResult failed(String message, long durationMillis) {
        return new SubAgentTestResult(Outcome.FAILED, message, List.of(), durationMillis);
    }
}
