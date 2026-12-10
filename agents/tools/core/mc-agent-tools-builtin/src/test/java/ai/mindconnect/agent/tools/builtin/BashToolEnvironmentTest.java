package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.common.env.InheritedEnvironment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * bash's output goes to the model, and {@code env} would print the server's database password and
 * provider keys: a command inherits what it needs to run and the names an operator lets through,
 * in the foreground and in the background alike.
 */
class BashToolEnvironmentTest {

    /** Variables bash sets itself, whatever it inherited. */
    private static final Set<String> SET_BY_BASH = Set.of("PWD", "SHLVL", "_", "OLDPWD");

    @TempDir
    Path tmp;

    /** A variable of this JVM's environment that no command needs, such as one the build tool set. */
    private String secret;

    @BeforeEach
    void pickAVariableACommandDoesNotNeed() {
        InheritedEnvironment standard = InheritedEnvironment.standard();
        secret = System.getenv().keySet().stream()
                .filter(name -> !standard.kept(name) && !SET_BY_BASH.contains(name) && name.matches("[A-Za-z_][A-Za-z0-9_]*"))
                .sorted().findFirst().orElse(null);
        assumeThat(secret).as("this JVM has a variable no command needs").isNotNull();
    }

    @Test
    void a_command_sees_no_variable_of_the_server_beyond_what_it_needs_to_run() {
        String out = new BashTool(tmp.toFile()).execute(Map.of("command", "compgen -e"));

        assertThat(names(out)).doesNotContain(secret)
                .allMatch(name -> InheritedEnvironment.standard().kept(name) || SET_BY_BASH.contains(name));
        if (System.getenv("PATH") != null) {
            assertThat(names(out)).contains("PATH");
        }
        if (System.getenv("HOME") != null) {
            assertThat(new BashTool(tmp.toFile()).execute(Map.of("command", "cd ~ && pwd")))
                    .isEqualTo(Path.of(System.getenv("HOME")).toString());
        }
        assertThat(new BashTool(tmp.toFile()).execute(Map.of("command", "ls " + tmp)))
                .as("a command is still found on the PATH").doesNotStartWith("Exit code");
    }

    @Test
    void a_name_the_operator_lets_through_arrives() {
        BashTool bash = new BashTool(FileRoots.basedOn(tmp), null, InheritedEnvironment.of(List.of(secret)));

        assertThat(names(bash.execute(Map.of("command", "compgen -e")))).contains(secret);
    }

    @Test
    void a_background_command_sees_no_variable_of_the_server_either() throws Exception {
        BashTool bash = new BashTool(FileRoots.basedOn(tmp), SessionId.random(), InheritedEnvironment.standard());

        String out = bash.execute(Map.of("command", "compgen -e", "background", true));

        Path logFile = Path.of(out.substring(out.indexOf("Log: ") + 5, out.indexOf('\n', out.indexOf("Log: "))));
        List<String> names = names(Files.readString(logFile));
        assertThat(names).isNotEmpty().doesNotContain(secret)
                .allMatch(name -> InheritedEnvironment.standard().kept(name) || SET_BY_BASH.contains(name));
    }

    /** The names {@code compgen -e} printed, one per line; the command echo of a log left out. */
    private static List<String> names(String exported) {
        return Arrays.stream(exported.split("\n")).filter(line -> !line.startsWith("$ ")).toList();
    }
}
