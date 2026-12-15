package ai.mindconnect.demo.voice;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * A microphone and a speaker on the voice WebSocket of a running server, with nothing but the JDK:
 * {@code java.net.http.WebSocket} for the connection, {@code javax.sound.sampled} for recording and
 * playback. Push to talk on the console: Enter starts recording, Enter again sends the recording
 * and {@code audio_end}. The transcript and the answer's tokens are printed as they come; each
 * {@code speech} frame is followed by one binary frame, its audio, which is played in order. A line
 * of text is sent as a typed message, {@code /bye} ends the conversation.
 *
 * <p>The protocol end to end: {@code start} once, audio as binary frames, {@code audio_end};
 * {@code ready}, {@code transcript}, {@code token}, {@code speech} plus audio, {@code done},
 * {@code turn_done} back. Talking while the agent speaks stops the playback and sends {@code cancel}.
 *
 * <p>The microphone records 16 kHz, 16 bit mono PCM, sent as a WAV file ({@code inputFormat: wav}).
 * The JDK plays WAV and raw PCM, not MP3, which is what a server speaks by default: set
 * {@code response_format} to {@code wav} on the {@code text-to-speech} LLM config. Audio the JDK
 * cannot play is saved to files instead.
 *
 * <pre>
 * java agents/demo/mc-agent-voice-demo/src/main/java/ai/mindconnect/demo/voice/VoiceDemo.java \
 *      ws://localhost:PORT/api/voice AGENT_ID
 * </pre>
 *
 * Settings come from the arguments or the environment: {@code MC_VOICE_URL}, {@code MC_AGENT_ID};
 * optional {@code MC_API_TOKEN} (a bearer token, needed when the server has authentication on; a
 * server started locally without Keycloak takes every request as its dev user), {@code MC_NAMESPACE},
 * {@code MC_VOICE_LANGUAGE}.
 */
public final class VoiceDemo {

    /** What the microphone records: plenty for speech, and a WAV every transcription model takes. */
    static final AudioFormat MICROPHONE = new AudioFormat(16_000f, 16, 1, true, false);
    /** The {@code pcm} output of OpenAI's speech endpoint: 24 kHz, 16 bit mono, little-endian, no header. */
    static final AudioFormat RAW_PCM = new AudioFormat(24_000f, 16, 1, true, false);
    private static final int PIECE_BYTES = 32 * 1024;
    private static final String PROMPT = "[Enter] talk   [text + Enter] write   [/bye] end";

    private VoiceDemo() {
    }

    public static void main(String[] args) throws Exception {
        String url = setting(args, 0, "MC_VOICE_URL");
        String agentId = setting(args, 1, "MC_AGENT_ID");
        if (url == null || agentId == null) {
            System.err.println("Usage: VoiceDemo <ws://host:port/api/voice> <agentId>   (or MC_VOICE_URL, MC_AGENT_ID)");
            System.err.println("Optional environment: MC_API_TOKEN, MC_NAMESPACE, MC_VOICE_LANGUAGE");
            System.exit(2);
        }
        WebSocket.Builder builder = HttpClient.newHttpClient().newWebSocketBuilder();
        String token = System.getenv("MC_API_TOKEN");
        if (token != null && !token.isBlank()) builder.header("Authorization", "Bearer " + token);
        String namespace = System.getenv("MC_NAMESPACE");
        if (namespace != null && !namespace.isBlank()) builder.header("X-Mindconnect-Namespace", namespace);

        try (Speaker speaker = new Speaker()) {
            Path folder = Files.createTempDirectory("voice-demo");
            Events events = new Events(System.out, spoken -> say(speaker, spoken, folder));
            WebSocket socket = builder.buildAsync(URI.create(url), events).join();
            send(socket, Json.command("start", "agentId", agentId,
                    "language", System.getenv("MC_VOICE_LANGUAGE"), "inputFormat", "wav"));
            talk(socket, speaker, events);
        }
    }

    /** Push to talk: reads the console until {@code /bye}, the end of input or the server closing. */
    private static void talk(WebSocket socket, Speaker speaker, Events events) throws Exception {
        BufferedReader console = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        Microphone microphone = null;
        for (String line = console.readLine(); line != null && !events.isClosed(); line = console.readLine()) {
            if (microphone != null) {
                byte[] wav = Wav.of(microphone.stop(), MICROPHONE);
                microphone = null;
                events.ignoreSpeech(false);
                sendAudio(socket, wav);
                send(socket, Json.command("audio_end"));
            } else if (line.isBlank()) {
                if (speaker.clear()) {
                    // Barge-in: the agent stops talking, and its turn with it.
                    events.ignoreSpeech(true);
                    send(socket, Json.command("cancel"));
                }
                try {
                    microphone = new Microphone(MICROPHONE);
                    System.out.println("(recording, Enter to send)");
                } catch (LineUnavailableException | IllegalArgumentException e) {
                    System.out.println("(no microphone: " + e.getMessage() + "; type instead)");
                }
            } else if (line.strip().equals("/bye")) {
                break;
            } else {
                events.ignoreSpeech(false);
                send(socket, Json.command("text", "text", line));
            }
        }
        if (!events.isClosed()) send(socket, Json.command("bye"));
        events.awaitClose();
    }

    private static void send(WebSocket socket, String command) {
        socket.sendText(command, true).join();
    }

    /** The recording in pieces, each a binary frame; the server puts them together until {@code audio_end}. */
    private static void sendAudio(WebSocket socket, byte[] audio) {
        for (int from = 0; from < audio.length; from += PIECE_BYTES) {
            int length = Math.min(PIECE_BYTES, audio.length - from);
            socket.sendBinary(ByteBuffer.wrap(audio, from, length), true).join();
        }
    }

    /** Plays a sentence, or saves it when the JDK cannot play its format. */
    private static void say(Speaker speaker, Spoken spoken, Path folder) {
        Sound sound = Sound.of(spoken.contentType(), spoken.audio());
        if (sound != null) {
            speaker.play(sound);
            return;
        }
        try {
            Path file = Files.write(folder.resolve(spoken.fileName()), spoken.audio());
            System.out.println("\n(" + spoken.contentType() + " cannot be played by the JDK, saved as " + file
                    + "; set response_format to wav on the text-to-speech LLM config to hear it)");
        } catch (IOException e) {
            System.err.println("Could not save the speech: " + e.getMessage());
        }
    }

    private static String setting(String[] args, int index, String variable) {
        String value = args.length > index ? args[index] : System.getenv(variable);
        return value == null || value.isBlank() ? null : value;
    }

    /** One spoken sentence: what the {@code speech} frame announced and the binary frame after it. */
    record Spoken(int seq, String text, String contentType, byte[] audio) {

        String fileName() {
            String subtype = contentType.substring(contentType.indexOf('/') + 1);
            return "speech-" + System.nanoTime() + "-" + seq + "." + (subtype.equals("mpeg") ? "mp3" : subtype);
        }
    }

    /** Audio the JDK can play: samples and their format. */
    record Sound(AudioFormat format, byte[] pcm) {

        /** The sound in a speech frame's audio, or {@code null} for a format the JDK cannot play (MP3, Opus, AAC). */
        static Sound of(String contentType, byte[] audio) {
            return switch (contentType) {
                case "audio/wav", "audio/wave", "audio/x-wav" -> Wav.read(audio);
                case "audio/pcm" -> new Sound(RAW_PCM, audio);
                default -> null;
            };
        }
    }

    /**
     * The server's frames, decoded: text frames are JSON events, printed as they come; a binary frame
     * is the audio of the {@code speech} event before it. Both may arrive in pieces.
     */
    static final class Events implements WebSocket.Listener {

        private final PrintStream out;
        private final Consumer<Spoken> speaker;
        private final StringBuilder text = new StringBuilder();
        private final ByteArrayOutputStream binary = new ByteArrayOutputStream();
        private final CountDownLatch closed = new CountDownLatch(1);
        private volatile boolean ignoringSpeech;
        private Spoken announced;
        private boolean answering;

        Events(PrintStream out, Consumer<Spoken> speaker) {
            this.out = out;
            this.speaker = speaker;
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence piece, boolean last) {
            text.append(piece);
            if (last) {
                event(text.toString());
                text.setLength(0);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer piece, boolean last) {
            byte[] bytes = new byte[piece.remaining()];
            piece.get(bytes);
            binary.writeBytes(bytes);
            if (last) {
                audio(binary.toByteArray());
                binary.reset();
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
            out.println("(connection closed: " + status + (reason.isEmpty() ? "" : " " + reason) + ")");
            closed.countDown();
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            out.println("(connection failed: " + error.getMessage() + ")");
            closed.countDown();
        }

        /** One whole JSON event. */
        void event(String json) {
            Map<String, Object> event = Json.object(json);
            switch (String.valueOf(event.get("type"))) {
                case "ready" -> out.println("Connected, session " + event.get("sessionId")
                        + (Boolean.TRUE.equals(event.get("speech")) ? "" : " (answers as text only)") + "\n" + PROMPT);
                case "transcript" -> out.println("you: " + event.get("text"));
                case "queued" -> out.println("(waits until another turn of the session has ended)");
                case "token" -> {
                    if (!answering) out.print("agent: ");
                    answering = true;
                    out.print(event.get("text"));
                    out.flush();
                }
                case "speech" -> announced = new Spoken(((Number) event.get("sequence")).intValue(),
                        (String) event.get("text"), (String) event.get("contentType"), null);
                case "done" -> endAnswer();
                case "incomplete" -> {
                    endAnswer();
                    out.println("(the agent waits for an approval or an answer; give it in the chat)");
                }
                case "turn_done" -> out.println(PROMPT);
                case "error" -> {
                    endAnswer();
                    out.println("error " + event.get("code") + ": " + event.get("message"));
                }
                default -> {
                    // A frame this client does not know: a newer server, ignored.
                }
            }
        }

        /** One whole binary frame: the audio of the sentence the last {@code speech} event announced. */
        void audio(byte[] audio) {
            Spoken sentence = announced;
            announced = null;
            if (sentence == null || ignoringSpeech) return;
            speaker.accept(new Spoken(sentence.seq(), sentence.text(), sentence.contentType(), audio));
        }

        /** After {@code cancel}: what is still on its way of the cancelled turn is not played. */
        void ignoreSpeech(boolean ignore) {
            ignoringSpeech = ignore;
        }

        boolean isClosed() {
            return closed.getCount() == 0;
        }

        void awaitClose() throws InterruptedException {
            closed.await(5, TimeUnit.SECONDS);
        }

        private void endAnswer() {
            if (answering) out.println();
            answering = false;
        }
    }

    /** Records from the default input device until stopped. */
    static final class Microphone {

        private final TargetDataLine line;
        private final ByteArrayOutputStream recorded = new ByteArrayOutputStream();
        private final Thread reader;

        Microphone(AudioFormat format) throws LineUnavailableException {
            line = AudioSystem.getTargetDataLine(format);
            line.open(format);
            line.start();
            reader = new Thread(this::read, "microphone");
            reader.start();
        }

        private void read() {
            byte[] buffer = new byte[4096];
            for (int read = line.read(buffer, 0, buffer.length); read > 0; read = line.read(buffer, 0, buffer.length)) {
                recorded.write(buffer, 0, read);
            }
        }

        /** Stops recording; the samples since the start. */
        byte[] stop() throws InterruptedException {
            line.stop();
            line.close();
            reader.join();
            return recorded.toByteArray();
        }
    }

    /** Plays sounds one after the other, on a thread of its own, so that receiving never waits for playback. */
    static final class Speaker implements AutoCloseable {

        private final BlockingQueue<Sound> queue = new LinkedBlockingQueue<>();
        private final Thread player = new Thread(this::run, "speaker");
        private volatile SourceDataLine playing;

        Speaker() {
            player.setDaemon(true);
            player.start();
        }

        void play(Sound sound) {
            queue.add(sound);
        }

        /** Stops what plays and drops what waits; whether there was anything. */
        boolean clear() {
            boolean busy = !queue.isEmpty() || playing != null;
            queue.clear();
            SourceDataLine line = playing;
            if (line != null) {
                line.stop();
                line.flush();
            }
            return busy;
        }

        private void run() {
            try {
                while (true) {
                    playOne(queue.take());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void playOne(Sound sound) {
            try (SourceDataLine line = AudioSystem.getSourceDataLine(sound.format())) {
                line.open(sound.format());
                line.start();
                playing = line;
                // Returns early when clear() stops the line; only a sentence played to its end is drained.
                if (line.write(sound.pcm(), 0, sound.pcm().length) == sound.pcm().length) line.drain();
            } catch (LineUnavailableException | IllegalArgumentException e) {
                System.err.println("Cannot play " + sound.format() + ": " + e.getMessage());
            } finally {
                playing = null;
            }
        }

        @Override
        public void close() {
            player.interrupt();
        }
    }

    /** A WAV file around PCM samples, and the samples out of one. */
    static final class Wav {

        private Wav() {
        }

        /** The canonical 44-byte header, then the samples. */
        static byte[] of(byte[] pcm, AudioFormat format) {
            int channels = format.getChannels();
            int bits = format.getSampleSizeInBits();
            int rate = (int) format.getSampleRate();
            return ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN)
                    .put(ascii("RIFF")).putInt(36 + pcm.length).put(ascii("WAVE"))
                    .put(ascii("fmt ")).putInt(16).putShort((short) 1).putShort((short) channels).putInt(rate)
                    .putInt(rate * channels * bits / 8).putShort((short) (channels * bits / 8)).putShort((short) bits)
                    .put(ascii("data")).putInt(pcm.length).put(pcm)
                    .array();
        }

        /**
         * The format from the {@code fmt } chunk and the samples of the {@code data} chunk. A data size
         * past the end, as a streamed WAV announces it, means "to the end".
         */
        static Sound read(byte[] wav) {
            ByteBuffer buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
            if (wav.length < 12 || !tag(wav, 0).equals("RIFF") || !tag(wav, 8).equals("WAVE")) {
                throw new IllegalArgumentException("Not a WAV file");
            }
            AudioFormat format = null;
            int at = 12;
            while (at + 8 <= wav.length) {
                long size = Integer.toUnsignedLong(buffer.getInt(at + 4));
                int body = at + 8;
                if (tag(wav, at).equals("fmt ")) {
                    int channels = buffer.getShort(body + 2);
                    int bits = buffer.getShort(body + 14);
                    format = new AudioFormat(buffer.getInt(body + 4), bits, channels, bits > 8, false);
                } else if (tag(wav, at).equals("data") && format != null) {
                    int end = (int) Math.min(wav.length, body + size);
                    return new Sound(format, Arrays.copyOfRange(wav, body, end));
                }
                long next = body + size + (size & 1);
                if (next > wav.length) break;
                at = (int) next;
            }
            throw new IllegalArgumentException("A WAV file without format or samples");
        }

        private static String tag(byte[] bytes, int at) {
            return new String(bytes, at, 4, StandardCharsets.US_ASCII);
        }

        private static byte[] ascii(String tag) {
            return tag.getBytes(StandardCharsets.US_ASCII);
        }
    }

    /** Just enough JSON for the protocol: commands written, events read into maps, lists and values. */
    static final class Json {

        private final String text;
        private int at;

        private Json(String text) {
            this.text = text;
        }

        /** A command: its type, then name and value pairs; a {@code null} value is left out. */
        static String command(String type, String... fields) {
            StringBuilder json = new StringBuilder("{\"type\":").append(quote(type));
            for (int i = 0; i + 1 < fields.length; i += 2) {
                if (fields[i + 1] != null) json.append(',').append(quote(fields[i])).append(':').append(quote(fields[i + 1]));
            }
            return json.append('}').toString();
        }

        static String quote(String value) {
            StringBuilder quoted = new StringBuilder("\"");
            for (char c : value.toCharArray()) {
                switch (c) {
                    case '"' -> quoted.append("\\\"");
                    case '\\' -> quoted.append("\\\\");
                    case '\n' -> quoted.append("\\n");
                    case '\r' -> quoted.append("\\r");
                    case '\t' -> quoted.append("\\t");
                    default -> quoted.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
                }
            }
            return quoted.append('"').toString();
        }

        @SuppressWarnings("unchecked")
        static Map<String, Object> object(String json) {
            if (new Json(json).value() instanceof Map<?, ?> map) return (Map<String, Object>) map;
            throw new IllegalArgumentException("Not a JSON object: " + json);
        }

        private Object value() {
            return switch (peek()) {
                case '{' -> map();
                case '[' -> list();
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> number();
            };
        }

        private Map<String, Object> map() {
            Map<String, Object> map = new LinkedHashMap<>();
            at++;
            if (peek() == '}') {
                at++;
                return map;
            }
            do {
                String key = string();
                expect(':');
                map.put(key, value());
            } while (expect(',', '}') == ',');
            return map;
        }

        private List<Object> list() {
            List<Object> list = new ArrayList<>();
            at++;
            if (peek() == ']') {
                at++;
                return list;
            }
            do {
                list.add(value());
            } while (expect(',', ']') == ',');
            return list;
        }

        private String string() {
            expect('"');
            StringBuilder string = new StringBuilder();
            for (char c = text.charAt(at++); c != '"'; c = text.charAt(at++)) {
                if (c != '\\') {
                    string.append(c);
                    continue;
                }
                char escaped = text.charAt(at++);
                switch (escaped) {
                    case 'n' -> string.append('\n');
                    case 'r' -> string.append('\r');
                    case 't' -> string.append('\t');
                    case 'b' -> string.append('\b');
                    case 'f' -> string.append('\f');
                    case 'u' -> {
                        string.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                        at += 4;
                    }
                    default -> string.append(escaped);
                }
            }
            return string.toString();
        }

        private Object literal(String word, Object value) {
            if (!text.startsWith(word, at)) throw new IllegalArgumentException("Bad JSON at " + at + ": " + text);
            at += word.length();
            return value;
        }

        private Number number() {
            int start = at;
            while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0) at++;
            String number = text.substring(start, at);
            if (number.isEmpty()) throw new IllegalArgumentException("Bad JSON at " + start + ": " + text);
            return number.matches("-?\\d+") ? (Number) Long.valueOf(number) : Double.valueOf(number);
        }

        private char expect(char... allowed) {
            char c = peek();
            at++;
            for (char one : allowed) {
                if (one == c) return c;
            }
            throw new IllegalArgumentException("Expected one of " + String.valueOf(allowed) + " at " + (at - 1) + ": " + text);
        }

        private char peek() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
            if (at >= text.length()) throw new IllegalArgumentException("Unexpected end of JSON: " + text);
            return text.charAt(at);
        }
    }
}
