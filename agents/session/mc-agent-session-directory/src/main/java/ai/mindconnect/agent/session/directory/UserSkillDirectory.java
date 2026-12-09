package ai.mindconnect.agent.session.directory;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.port.out.SkillResolver;

/**
 * Where a user's own {@code SKILL.md} files live. A template, for the same
 * reason the instruction files' is: {@code ~/.mindconnect/skills} is right
 * on a desktop, and on a server it would be the service account's skills for
 * everybody — put {@code {user}} in it and each user gets their own.
 */
public final class UserSkillDirectory {

    /** The value that switches the users' own skills off. */
    public static final String OFF = "off";

    /** {@code null} when the users' own skills are switched off. */
    private final String template;

    private UserSkillDirectory(String template) {
        this.template = template;
    }

    /**
     * @param template a plain path, or one carrying {@code {user}}; blank is
     *                 {@code ~/.mindconnect/skills}, {@link #OFF} none
     */
    public static UserSkillDirectory of(String template) {
        if (template == null || template.isBlank()) {
            String home = System.getProperty("user.home");
            return new UserSkillDirectory(home == null || home.isBlank() ? null : home + "/" + SettingsFilePlugin.DIRECTORY_NAME + "/skills");
        }
        return new UserSkillDirectory(OFF.equalsIgnoreCase(template.strip()) ? null : template.strip());
    }

    /** The user's skills as an agent loads them; none when the users' own skills are switched off. */
    public SkillResolver skillResolver(String userId) {
        return new DirectorySkillResolver(directory(userId).orElse(null));
    }

    private Optional<Path> directory(String userId) {
        if (template == null) {
            return Optional.empty();
        }
        try {
            if (!template.contains(UserPath.USER_PLACEHOLDER)) {
                return Optional.of(UserPath.expand(template));
            }
            if (userId == null || userId.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(UserPath.expand(
                    template.replace(UserPath.USER_PLACEHOLDER, UserPath.pathSafe(userId))));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
