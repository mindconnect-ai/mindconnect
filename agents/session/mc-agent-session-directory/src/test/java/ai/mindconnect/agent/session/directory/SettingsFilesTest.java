package ai.mindconnect.agent.session.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;


import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.jackson.JsonMapperFactory;

/** The settings files of the user and of the project, as rules, model settings and approvals for good. */
class SettingsFilesTest {

    private static final AgentDefinition CODER = AgentDefinition.of("coder", "Codes.", "You code.");

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScopeSupplier scope = ScopeSupplier.fixed(new Namespace("default"));
    private final SessionStore sessions = new DefaultSessionStore(new InMemorySessionRepository(scope),
            new InMemorySessionMessageRepository(scope, Clock.systemUTC()));
    private final JsonMapperFactory mappers = new JsonMapperFactory(java.util.List.of());
    private SettingsFiles files;

    @BeforeEach
    void read() {
        files = files();
    }

    @Test
    void the_projects_allow_and_model_are_ignored_and_its_deny_applies() throws IOException {
        write(home.resolve("settings.json"), """
                {"model": "home-model", "temperature": 0.5, "permissions": {"allow": ["bash"]}}""");
        write(project.resolve(".mindconnect/settings.json"), """
                {"model": "project-model", "permissions": {"allow": ["file_write"], "deny": ["bash"]}}""");
        Session session = session(project);

        assertThat(effect(session, "bash")).isEqualTo(PermissionEffect.DENY);
        assertThat(effect(session, "file_write")).as("unruled, not allowed by the project")
                .isEqualTo(PermissionEffect.ASK);
        assertThat(files.layers(session)).extracting(ModelSettings::model).containsExactly("home-model");
        assertThat(files.layers(session).get(0).temperature()).isEqualTo(0.5);
    }

    @Test
    void the_projects_ask_cannot_widen_the_users_deny() throws IOException {
        write(home.resolve("settings.json"), "{\"permissions\": {\"deny\": [\"bash\"]}}");
        write(project.resolve(".mindconnect/settings.json"), "{\"permissions\": {\"ask\": [\"bash\", \"grep\"]}}");
        Session session = session(project);

        assertThat(effect(session, "bash")).isEqualTo(PermissionEffect.DENY);
        assertThat(effect(session, "grep")).isEqualTo(PermissionEffect.ASK);
    }

    @Test
    void an_ask_every_time_list_in_either_file_beats_ask_and_allow_and_gives_way_to_deny() throws IOException {
        write(home.resolve("settings.json"), """
                {"permissions": {"allow": ["file_write"], "deny": ["bash"]}}""");
        write(project.resolve(".mindconnect/settings.json"), """
                {"permissions": {"askEveryTime": ["file_write", "bash"], "ask": ["file_write"]}}""");
        Session session = session(project);

        assertThat(effect(session, "bash")).isEqualTo(PermissionEffect.DENY);
        assertThat(effect(session, "file_write")).isEqualTo(PermissionEffect.ASK_EVERY_TIME);
    }

    @Test
    void a_session_without_a_working_directory_has_the_users_file_only() throws IOException {
        write(home.resolve("settings.json"), "{\"permissions\": {\"ask\": [\"bash\"]}}");

        assertThat(files.rules(session(null))).containsExactly(PermissionRule.ask("bash"));
    }

    @Test
    void a_missing_or_empty_file_says_nothing() throws IOException {
        write(project.resolve(".mindconnect/settings.json"), "  \n");

        assertThat(files.rules(session(project))).isEmpty();
        assertThat(files.layers(session(project))).containsOnly(ModelSettings.NONE);
    }

    @Test
    void a_malformed_file_is_named_in_the_error() throws IOException {
        Path file = home.resolve("settings.json");
        write(file, "{\"permissions\": ");

        assertThatThrownBy(() -> files.rules(session(null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(file.toString());
    }

    @Test
    void a_field_of_the_wrong_type_is_named_with_its_file() throws IOException {
        Path file = home.resolve("settings.json");
        write(file, "{\"temperature\": \"hot\", \"permissions\": {\"allow\": \"bash\"}}");
        Path projectFile = project.resolve(".mindconnect/settings.json");
        write(projectFile, "{\"permissions\": {\"deny\": [1]}}");

        assertThatThrownBy(() -> files.layers(session(null))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(file.toString()).hasMessageContaining("'temperature'");
        assertThatThrownBy(() -> files.rules(session(null))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(file.toString()).hasMessageContaining("'permissions.allow'");
        assertThatThrownBy(() -> files.rules(session(project))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(projectFile.toString()).hasMessageContaining("'permissions.deny'");
    }

    @Test
    void allowed_always_lands_in_the_users_file_under_the_project_and_survives_a_rebuild() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": \"m\", \"permissions\": {\"ask\": [\"grep\"]}}");
        write(project.resolve(".mindconnect/settings.json"), "{\"permissions\": {\"ask\": [\"bash\"]}}");
        Session session = session(project);

        files.remember(session.id(), "bash");

        SettingsFiles rebuilt = files();
        assertThat(rebuilt.approved(session.id(), "bash")).isTrue();
        assertThat(rebuilt.approved(session(null).id(), "bash")).as("only for that project").isFalse();
        Map<String, Object> written = mappers.create().readValue(home.resolve("settings.json").toFile(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
        assertThat(written).containsEntry("model", "m")
                .containsEntry("permissions", Map.of("ask", java.util.List.of("grep")))
                .containsEntry("projects", Map.of(project.toAbsolutePath().normalize().toString(),
                        Map.of("permissions", Map.of("allow", java.util.List.of("bash")))));
        assertThat(project.resolve(".mindconnect/settings.json")).content().doesNotContain("allow");
    }

    @Test
    void allowed_always_outside_a_project_is_written_to_the_users_top_level_allow_list() {
        Session session = session(null);

        files.remember(session.id(), "bash");

        assertThat(files().approved(session.id(), "bash")).isTrue();
        assertThat(files.rules(session)).containsExactly(PermissionRule.allow("bash"));
    }

    @Test
    void the_model_of_the_users_file_is_read_before_a_runtime_is_built() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": \"home-model\"}");

        assertThat(SettingsFilePlugin.model(home)).contains("home-model");
        assertThat(SettingsFilePlugin.model(project)).isEmpty();
    }

    @Test
    void the_permission_rules_of_a_file_shaped_like_settings_json_are_read_for_a_program_of_its_own() throws IOException {
        Path company = home.resolve("company-policy.json");
        write(company, """
                {"permissions": {"allow": ["grep"], "deny": ["bash"], "askEveryTime": ["file_write"]},
                 "projects": {"/srv/shop": {"permissions": {"allow": ["bash"]}}}}""");

        assertThat(SettingsFilePlugin.permissionRules(company)).containsExactly(PermissionRule.deny("bash"),
                PermissionRule.askEveryTime("file_write"), PermissionRule.allow("grep"));
        assertThat(SettingsFilePlugin.permissionRules(home.resolve("missing.json"))).isEmpty();
    }

    @Test
    void the_default_home_is_dot_mindconnect_in_the_accounts_home() {
        assertThat(SettingsFilePlugin.DEFAULT_HOME).isEqualTo(Path.of(System.getProperty("user.home"), ".mindconnect"));
    }

    @Test
    void a_model_the_users_file_names_has_to_be_one_of_the_configs_given() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": \"home-model\"}");

        assertThat(SettingsFilePlugin.modelAmong(home, List.of("other", "home-model"))).contains("home-model");
        assertThat(SettingsFilePlugin.modelAmong(project, List.of("other"))).isEmpty();
        assertThat(SettingsFilePlugin.modelAmong(home, List.of())).as("no configs to check against")
                .contains("home-model");
        assertThatThrownBy(() -> SettingsFilePlugin.modelAmong(home, List.of("other")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(home.resolve("settings.json").toString()).hasMessageContaining("home-model")
                .hasMessageContaining("[other]");
    }

    private SettingsFiles files() {
        return new SettingsFiles(home, () -> sessions, mappers::create);
    }

    private PermissionEffect effect(Session session, String toolName) {
        // The strongest rule of the files that covers the tool; ask where none does.
        return files.rules(session).stream().filter(rule -> rule.covers(toolName)).map(PermissionRule::effect)
                .max(Comparator.naturalOrder()).orElse(PermissionEffect.ASK);
    }

    private Session session(Path workingDirectory) {
        Session session = new Session(SessionId.of("s-" + System.nanoTime()), UserId.of("ada"), Optional.empty(), CODER,
                workingDirectory == null ? Map.of() : Map.of(Session.WORKING_DIRECTORY, workingDirectory.toString()),
                Instant.EPOCH);
        sessions.create(session);
        return session;
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
