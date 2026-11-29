package ai.mindconnect.llm.gateway.api.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmTranscriptionGatewayRequestTest {

    @Test
    void anEmptyRecordingIsRejectedBeforeAnyCall() {
        assertThatThrownBy(() -> LlmTranscriptionGatewayRequest.of(new byte[0], "speech.webm", "audio/webm"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("audio");
    }
}
