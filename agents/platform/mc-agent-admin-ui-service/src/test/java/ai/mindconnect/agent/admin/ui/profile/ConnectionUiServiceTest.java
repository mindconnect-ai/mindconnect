package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.credentials.service.ConnectionTools;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.function.Function;
import java.util.function.Supplier;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Editing a connection made by signing in: the form offers the name and
 * nothing else, and saving it keeps the token and the app registration.
 */
class ConnectionUiServiceTest {

    /** Without a signed-in user the screen acts for this one. */
    private static final UserId ME = UserId.of("mc_user");

    private static final Schema MAILBOX = Schema.object()
            .prop("host", Schema.string().description("Your IMAP server."))
            .prop("password", Schema.string().format(Schema.Format.PASSWORD))
            .require("host", "password");

    /** A provider that can be filled in by hand or signed in to. */
    private static final ConnectionSpec EMAIL = ConnectionSpec.form("email", "Mailbox", MAILBOX)
            .acquire(Acquisition.OAuth.of("ms-graph", "Mail.Read"))
            .allowingSeveral();

    private final ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository(),
            Clock.systemUTC(), new ConnectionTools(provider(registry(EMAIL)), connection -> connection, Optional::empty));
    private final ConnectionUiService ui = new ConnectionUiService(
            RegistryRuntime.offering(ConnectionService.class, service));

    @Test
    void the_edit_form_of_a_signed_in_connection_offers_the_name_only() throws Exception {
        Connection signedIn = signedIn();

        String json = json(ui.edit(ME, signedIn.id().value()));

        assertThat(json).contains("\"label\"").contains("Signed in at the provider")
                .doesNotContain("\"host\"").doesNotContain("\"password\"");
    }

    @Test
    void saving_the_edit_of_a_signed_in_connection_keeps_its_token_and_app_registration() {
        Connection signedIn = signedIn();

        // Even a body that carries the schema's fields changes the name only.
        ui.update(ME, signedIn.id().value(),
                Map.of("label", "Work", "host", "imap.example.com", "password", ""));

        Connection saved = service.find(ME, signedIn.id()).orElseThrow();
        assertThat(saved.label()).isEqualTo("Work");
        assertThat(saved.key()).isEqualTo(signedIn.key());
        assertThat(saved.credentials()).isEqualTo(signedIn.credentials());
        assertThat(saved.settings()).isEqualTo(signedIn.settings());
    }

    @Test
    void a_hand_filled_connection_still_gets_the_whole_form() throws Exception {
        Connection typed = service.add(ME, "email", "Privat",
                Map.of("host", "imap.example.com", "password", "s3cret"), Set.of("password"));

        String json = json(ui.edit(ME, typed.id().value()));

        assertThat(json).contains("\"host\"").contains("\"password\"").doesNotContain("Signed in at the provider");
    }

    @Test
    void the_list_that_answers_an_add_or_an_edit_shows_the_verdict_of_the_test_run_for_it() throws Exception {
        ConnectionService refusing = new DefaultConnectionService(new InMemoryConnectionRepository(), Clock.systemUTC(),
                new ConnectionTools(provider(registry(connection -> ConnectionTest.failed("Wrong password"), EMAIL)),
                        connection -> connection, Optional::empty));
        ConnectionUiService screen = new ConnectionUiService(RegistryRuntime.offering(ConnectionService.class, refusing));
        Map<String, Object> form = Map.of("label", "Privat", "host", "imap.example.com", "password", "s3cret");

        String added = json(screen.add(ME, "email", form));
        Connection stored = refusing.getConnections(ME, "email").getFirst();
        refusing.markUsable(stored.id());
        String edited = json(screen.update(ME, stored.id().value(), form));

        assertThat(added).contains("error — Wrong password").doesNotContain("\"connected\"");
        assertThat(edited).contains("error — Wrong password").doesNotContain("\"connected\"");
    }

    @Test
    void reconnect_opens_a_dialog_whose_sign_in_names_this_connection() throws Exception {
        Connection signedIn = signedIn();

        String json = json(ui.reconnect(ME, signedIn.id().value()));

        assertThat(json).contains("/admin/oauth/authorize/email?connection=" + signedIn.id().value())
                .contains("tools keep referring to it as \\\"" + signedIn.key());
    }

    @Test
    void reconnect_does_not_reach_another_users_connection() throws Exception {
        Connection bobs = service.attach(UserId.of("bob"), "email", "Microsoft",
                new OAuth2UserCreds("at-1", "rt-1", Instant.now().plusSeconds(3600), List.of(), Map.of()), Map.of());

        String json = json(ui.reconnect(ME, bobs.id().value()));

        assertThat(json).contains("That connection is not there any more").doesNotContain("authorize");
    }

    @Test
    void every_action_on_another_users_connection_answers_like_one_that_does_not_exist() throws Exception {
        Connection bobs = service.add(UserId.of("bob"), "email", "Privat",
                Map.of("host", "imap.example.com", "password", "s3cret"), Set.of("password"));
        String missing = ConnectionId.random().value();
        List<Function<String, Object>> actions = List.of(id -> ui.edit(ME, id),
                id -> ui.update(ME, id, Map.of("label", "Mine now")), id -> ui.test(ME, id),
                id -> ui.makeDefault(ME, id), id -> ui.remove(ME, id));

        for (Function<String, Object> action : actions) {
            assertThat(json(action.apply(bobs.id().value()))).isEqualTo(json(action.apply(missing)));
        }
        assertThat(service.find(UserId.of("bob"), bobs.id()).orElseThrow().label()).isEqualTo("Privat");
    }

    @Test
    void a_hand_filled_connection_has_nothing_to_reconnect() throws Exception {
        Connection typed = service.add(ME, "email", "Privat",
                Map.of("host", "imap.example.com", "password", "s3cret"), Set.of("password"));

        assertThat(json(ui.reconnect(ME, typed.id().value()))).contains("Nothing to reconnect");
    }

    @Test
    void only_a_provider_that_signs_in_offers_reconnect_and_stresses_it_while_one_is_broken() {
        Connection signedIn = signedIn();
        ConnectionSpec typedOnly = ConnectionSpec.form("imap", "Mailbox", MAILBOX);

        assertThat(rowAction(new ConnectionListComponent.Card(typedOnly, List.of(), false), "reconnect")).isEmpty();
        assertThat(rowAction(new ConnectionListComponent.Card(EMAIL, List.of(signedIn), false), "reconnect"))
                .get().extracting(UiAction::getStyle).isEqualTo(UiAction.Style.SECONDARY);
        Connection broken = signedIn.withState(ConnectionState.EXPIRED, "revoked");
        assertThat(rowAction(new ConnectionListComponent.Card(EMAIL, List.of(broken), false), "reconnect"))
                .get().extracting(UiAction::getStyle).isEqualTo(UiAction.Style.PRIMARY);
    }

    private static Optional<UiAction> rowAction(ConnectionListComponent.Card card, String id) {
        return ConnectionListComponent.table(card).getRowActions().stream()
                .filter(action -> id.equals(action.getId())).findFirst();
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private Connection signedIn() {
        return service.attach(ME, "email", "Microsoft",
                new OAuth2UserCreds("at-1", "rt-1", Instant.now().plusSeconds(3600), List.of(), Map.of()),
                Map.of("oauthProvider", "ms-graph"));
    }

    private static String json(Object value) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(value);
    }

    private static ToolRegistry registry(ConnectionSpec... specs) {
        return registry(null, specs);
    }

    /** The tools of {@code specs}, each provider tested by {@code tester} where it is given. */
    private static ToolRegistry registry(ConnectionTester tester, ConnectionSpec... specs) {
        List<ConnectionSpec> declared = List.of(specs);
        return new ToolRegistry() {
            @Override public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> scope) {
                return Optional.empty();
            }
            @Override public List<ConnectionSpec> connectionSpecs() { return declared; }
            @Override public Optional<ConnectionTester> connectionTesterOf(String provider) {
                return Optional.ofNullable(tester);
            }
        };
    }

    /** What a host hands out: {@code value}, empty for null. */
    private static <T> Supplier<Optional<T>> provider(T value) {
        return () -> Optional.ofNullable(value);
    }
}
