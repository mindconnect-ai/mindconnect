package ai.mindconnect.agent.session.directory;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * The settings files that hold for a session: the user's {@code settings.json} in their home, and
 * the project's {@value SettingsFilePlugin#PROJECT_SETTINGS} in the session's working directory.
 *
 * <p>The project's file may only narrow: its {@code ask}, {@code askEveryTime} and {@code deny} lists
 * apply, its {@code allow} list and its model fields do not. A cloned repository must not be able to
 * allow a tool or choose a model. No file widens what another one narrows: of the rules that cover a
 * tool the strongest holds, whatever their order.
 *
 * <p>"Allow always" is a line in the user's file, under {@code projects} and the absolute working
 * directory — or in the top-level {@code allow} list for a session without one — so it holds for
 * every later session there, and the user can read and take back what they allowed.
 */
final class SettingsFiles implements PermissionRuleSource, ModelSettingsResolver, ApprovalMemory {

    private final Path userFile;
    private final Supplier<SessionStore> sessions;
    private final Supplier<ObjectMapper> json;

    SettingsFiles(Path userDirectory, Supplier<SessionStore> sessions, Supplier<ObjectMapper> json) {
        this.userFile = userDirectory.resolve(SettingsFilePlugin.FILE_NAME);
        this.sessions = sessions;
        this.json = json;
    }

    @Override
    public List<PermissionRule> rules(Session session) {
        SettingsFile user = user();
        SettingsFile project = project(session);
        String scope = projectKey(session);
        List<PermissionRule> rules = new ArrayList<>();
        for (String list : List.of("deny", "askEveryTime", "ask", "allow")) {
            List<String> tools = new ArrayList<>(user.projectPermissions(scope, list));
            tools.addAll(user.permissions(list));
            if (project != null && !"allow".equals(list)) {
                tools.addAll(project.permissions(list));
            }
            tools.forEach(tool -> rules.add(switch (list) {
                case "deny" -> PermissionRule.deny(tool);
                case "askEveryTime" -> PermissionRule.askEveryTime(tool);
                case "ask" -> PermissionRule.ask(tool);
                default -> PermissionRule.allow(tool);
            }));
        }
        return rules;
    }

    /** The user's model settings: their default, below the session's and the agent's. */
    @Override
    public List<ModelSettings> layers(Session session) {
        return List.of(user().modelSettings());
    }

    /**
     * What was allowed always for the session's project, also where a file asks: the user answered that
     * for good. Not asked for a tool a rule asks about every time.
     */
    @Override
    public boolean approved(SessionId sessionId, String toolName) {
        return sessions.get().find(sessionId).map(session -> allowed(session).contains(toolName)).orElse(false);
    }

    @Override
    public synchronized void remember(SessionId sessionId, String toolName) {
        sessions.get().find(sessionId).ifPresent(session -> user().allow(projectKey(session), toolName));
    }

    private List<String> allowed(Session session) {
        String scope = projectKey(session);
        return scope == null ? user().permissions("allow") : user().projectPermissions(scope, "allow");
    }

    private SettingsFile user() {
        return SettingsFile.read(userFile, json.get());
    }

    /** The project's file, or {@code null} for a session without a working directory. */
    private SettingsFile project(Session session) {
        Path working = workingDirectory(session);
        return working == null ? null : SettingsFile.read(working.resolve(SettingsFilePlugin.PROJECT_SETTINGS), json.get());
    }

    /** The absolute working directory, the key of the project in the user's file; {@code null} without one. */
    private static String projectKey(Session session) {
        Path working = workingDirectory(session);
        return working == null ? null : working.toAbsolutePath().normalize().toString();
    }

    private static Path workingDirectory(Session session) {
        if (session.metadata().get(Session.WORKING_DIRECTORY) instanceof String working && !working.isBlank()) {
            try {
                return Path.of(working);
            } catch (InvalidPathException e) {
                // A working directory that is no path has no settings file.
            }
        }
        return null;
    }
}
