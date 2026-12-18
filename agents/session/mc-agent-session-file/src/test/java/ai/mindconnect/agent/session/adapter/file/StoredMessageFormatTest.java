package ai.mindconnect.agent.session.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.jackson.TurnMessageJsonModule;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.domain.StoredSteering;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * Message files as the store wrote them while a turn id was a plain string (resources under
 * {@code stored/sessions}, written by that code) read back with their turn and are written again
 * in the same form. The Postgres store and the turn task's payload hold the same
 * {@link TurnMessageConverter} map, which the second test holds to its old form. A mapper that
 * carries the REST API's modules writes the message and steering files as the plain one does.
 */
class StoredMessageFormatTest {

    private static final SessionId SESSION = SessionId.of("8f1c2a40-0b7e-4c55-9d1e-3a6b2f9e7c11");
    private static final TurnId TURN = TurnId.of("5d0b6c1e-2f4a-4e8b-a3c9-71e2d4b6f0a8");

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule());

    @TempDir
    Path directory;

    @Test
    void message_files_written_before_turn_ids_were_typed_read_back_and_are_written_unchanged() throws IOException {
        Path messages = directory.resolve("default/sessions").resolve(SESSION.value()).resolve("messages");
        copy(stored(), directory.resolve("default/sessions"));
        Map<Path, String> before = contents(messages);
        FileSessionMessageRepository repository = new FileSessionMessageRepository(directory, json,
                ScopeSupplier.withHome(new Namespace("default")), Clock.systemUTC());

        List<StoredMessage> read = repository.findBySession(SESSION);
        repository.restore(SESSION, read);

        assertThat(read).extracting(stored -> stored.message().turnId())
                .containsExactly(TURN, TURN, TURN, TURN, TURN, null);
        // Renamed to name their turn when the session's messages were first opened; what they hold is the same.
        assertThat(trees(contents(messages)).values()).containsExactlyInAnyOrderElementsOf(trees(before).values());
    }

    /** As the REST API's mapper is: its module for messages and its paths as plain text. */
    private final ObjectMapper hosts = new JsonMapperFactory(List.of(new IdJsonModule(), new TurnMessageJsonModule(),
            new SimpleModule("api-paths").addSerializer(Path.class, ToStringSerializer.instance))).create()
            .registerModule(new JavaTimeModule());

    @Test
    void a_mapper_that_writes_messages_for_an_api_writes_the_message_files_unchanged() throws IOException {
        // The host's mapper is the stores' too: the API's modules must not reach the files.
        Path messages = directory.resolve("default/sessions").resolve(SESSION.value()).resolve("messages");
        copy(stored(), directory.resolve("default/sessions"));
        Map<Path, String> before = contents(messages);
        FileSessionMessageRepository repository = new FileSessionMessageRepository(directory, hosts,
                ScopeSupplier.withHome(new Namespace("default")), Clock.systemUTC());

        repository.restore(SESSION, repository.findBySession(SESSION));

        assertThat(trees(contents(messages)).values()).containsExactlyInAnyOrderElementsOf(trees(before).values());
    }

    @Test
    void message_files_named_before_their_turn_was_part_of_the_name_are_renamed_once_and_read_by_turn()
            throws IOException {
        Path messages = directory.resolve("default/sessions").resolve(SESSION.value()).resolve("messages");
        copy(stored(), directory.resolve("default/sessions"));
        FileSessionMessageRepository repository = new FileSessionMessageRepository(directory, json,
                ScopeSupplier.withHome(new Namespace("default")), Clock.systemUTC());

        List<StoredMessage> ofTheTurn = repository.findByTurn(SESSION, TURN);

        assertThat(ofTheTurn).extracting(stored -> stored.message().id())
                .containsExactlyInAnyOrder("m-1", "m-2", "m-3", "m-4", "m-5");
        assertThat(contents(messages).keySet()).extracting(Path::toString).containsExactlyInAnyOrder(
                "0000000001_m-1@" + TURN.value() + ".json", "0000000002_m-2@" + TURN.value() + ".json",
                "0000000003_m-3@" + TURN.value() + ".json", "0000000004_m-4@" + TURN.value() + ".json",
                "0000000005_m-5@" + TURN.value() + ".json", "0000000006_m-6.json");
        assertThat(repository.findBySession(SESSION)).hasSize(6);
        assertThat(repository.findByTurn(SESSION, TurnId.of("another"))).isEmpty();
    }

    @Test
    void a_message_as_the_converter_wrote_it_before_turn_ids_were_typed_is_written_as_the_same_map() throws IOException {
        TurnMessageConverter converter = new TurnMessageConverter();
        for (String file : contents(stored().resolve(SESSION.value()).resolve("messages")).values()) {
            Map<String, Object> message = json.convertValue(json.readTree(file).get("message"), new TypeReference<>() { });

            TurnMessage read = converter.fromJson(message);

            assertThat((JsonNode) json.valueToTree(converter.toJson(read))).isEqualTo(json.valueToTree(message));
        }
    }

    @Test
    void a_mapper_that_writes_messages_for_an_api_writes_steering_as_the_plain_mapper_does() throws IOException {
        SessionSteering steering = SessionSteering.none(SESSION).with(new WaitingMessage("w-1",
                WaitingMessage.Kind.STEERING, TURN, List.of(new ContentPart.Text("Skip vendor C."),
                        new ContentPart.Image(new ContentPart.MediaSource.FileId("f-1"), ContentPart.Image.Detail.AUTO,
                                "chart.png")), Instant.parse("2026-12-01T10:00:00Z")));
        Path plainBase = directory.resolve("plain");
        Path hostsBase = directory.resolve("hosts");
        new FileSessionRepository(plainBase, json, ScopeSupplier.withHome(new Namespace("default")),
                AccessFilterSupplier.ALL).updateSteering(SESSION, kept -> steering);
        FileSessionRepository written = new FileSessionRepository(hostsBase, hosts,
                ScopeSupplier.withHome(new Namespace("default")), AccessFilterSupplier.ALL);
        written.updateSteering(SESSION, kept -> steering);

        String file = "default/sessions/" + SESSION.value() + "/steering.json";
        assertThat(json.readTree(Files.readString(hostsBase.resolve(file))))
                .isEqualTo(json.readTree(Files.readString(plainBase.resolve(file))));
        assertThat(written.getSteering(SESSION)).isEqualTo(steering);
        assertThat((JsonNode) hosts.valueToTree(StoredSteering.of(steering)))
                .isEqualTo(json.valueToTree(StoredSteering.of(steering)));
    }

    /** As JSON trees: a message's metadata keeps no order of its keys, before or after. */
    private Map<Path, JsonNode> trees(Map<Path, String> files) {
        return files.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, file -> {
            try {
                return json.readTree(file.getValue());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }));
    }

    private static Path stored() {
        try {
            return Path.of(StoredMessageFormatTest.class.getResource("/stored/sessions").toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path each : files.toList()) {
                Path target = to.resolve(from.relativize(each).toString());
                if (Files.isDirectory(each)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(each, target);
                }
            }
        }
    }

    private static Map<Path, String> contents(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.collect(Collectors.toMap(Path::getFileName, file -> {
                try {
                    return Files.readString(file).strip();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }));
        }
    }
}
