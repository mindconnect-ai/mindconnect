package ai.mindconnect.agent.voice.websocket;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VoiceHandshakeHandlerTest {

    @Test
    void a_voice_connection_agrees_to_no_compression_though_browser_and_server_offer_it() {
        var deflate = new WebSocketExtension("permessage-deflate");

        assertThat(new VoiceHandshakeHandler().filterRequestedExtensions(null, List.of(deflate), List.of(deflate)))
                .isEmpty();
    }
}
