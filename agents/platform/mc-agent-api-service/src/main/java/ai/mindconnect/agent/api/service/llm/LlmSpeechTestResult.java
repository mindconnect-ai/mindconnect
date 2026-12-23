package ai.mindconnect.agent.api.service.llm;

/** What a text-to-speech config answered to a test: the {@code audio} of {@code contentType}, absent when it failed. */
public record LlmSpeechTestResult(LlmConfigTestResult result, byte[] audio, String contentType) {
}
