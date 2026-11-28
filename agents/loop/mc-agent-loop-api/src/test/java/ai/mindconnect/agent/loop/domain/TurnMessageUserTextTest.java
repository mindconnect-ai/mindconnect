package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TurnMessageUserTextTest {

    @Test
    void aUserMessageOfPlainTextHasThatTextAsItsOnlyPart() {
        TurnMessage message = TurnMessage.user("What time is it?");

        assertThat(message.type()).isEqualTo(TurnMessage.Type.USER);
        assertThat(message.content()).containsExactly(new ContentPart.Text("What time is it?"));
    }
}
