package ai.mindconnect.demo.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import ai.mindconnect.demo.voice.VoiceDemo.Sound;
import ai.mindconnect.demo.voice.VoiceDemo.Wav;

class WavTest {

    private final byte[] samples = {1, 2, 3, 4, 5, 6};

    @Test
    void the_recording_gets_the_canonical_header() {
        byte[] wav = Wav.of(samples, VoiceDemo.MICROPHONE);
        ByteBuffer header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);

        assertThat(new String(wav, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(header.getInt(4)).isEqualTo(36 + samples.length);
        assertThat(new String(wav, 8, 8, StandardCharsets.US_ASCII)).isEqualTo("WAVEfmt ");
        assertThat(header.getShort(20)).isEqualTo((short) 1);       // PCM
        assertThat(header.getShort(22)).isEqualTo((short) 1);       // mono
        assertThat(header.getInt(24)).isEqualTo(16_000);            // sample rate
        assertThat(header.getInt(28)).isEqualTo(32_000);            // bytes per second
        assertThat(header.getShort(32)).isEqualTo((short) 2);       // bytes per frame
        assertThat(header.getShort(34)).isEqualTo((short) 16);      // bits
        assertThat(new String(wav, 36, 4, StandardCharsets.US_ASCII)).isEqualTo("data");
        assertThat(header.getInt(40)).isEqualTo(samples.length);
        assertThat(Arrays.copyOfRange(wav, 44, wav.length)).isEqualTo(samples);
    }

    @Test
    void a_wav_is_read_back_into_format_and_samples() {
        Sound sound = Wav.read(Wav.of(samples, VoiceDemo.RAW_PCM));

        assertThat(sound.format().matches(VoiceDemo.RAW_PCM)).isTrue();
        assertThat(sound.pcm()).isEqualTo(samples);
    }

    @Test
    void a_streamed_wav_with_an_open_data_size_and_an_extra_chunk_is_read_to_its_end() {
        byte[] wav = Wav.of(samples, VoiceDemo.RAW_PCM);
        ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN).putInt(40, 0xFFFFFFFF);
        byte[] list = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
                .put("LIST".getBytes(StandardCharsets.US_ASCII)).putInt(2).put((byte) 0).put((byte) 0).array();
        byte[] withList = new byte[wav.length + list.length];
        System.arraycopy(wav, 0, withList, 0, 36);
        System.arraycopy(list, 0, withList, 36, list.length);
        System.arraycopy(wav, 36, withList, 36 + list.length, wav.length - 36);

        assertThat(Wav.read(withList).pcm()).isEqualTo(samples);
    }

    @Test
    void what_the_jdk_cannot_play_is_no_sound() {
        assertThat(Sound.of("audio/mpeg", samples)).isNull();
        assertThat(Sound.of("audio/pcm", samples).format()).isEqualTo(VoiceDemo.RAW_PCM);
        assertThatThrownBy(() -> Wav.read(samples)).isInstanceOf(IllegalArgumentException.class);
    }
}
