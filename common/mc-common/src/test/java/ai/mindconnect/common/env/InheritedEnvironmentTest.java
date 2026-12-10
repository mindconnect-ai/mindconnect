package ai.mindconnect.common.env;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A started process is somebody else's code, or a model's command. It gets what
 * a command needs to run, and not the secrets this process was started with.
 */
class InheritedEnvironmentTest {

    @Test
    void the_secrets_of_this_process_stay_behind() {
        Map<String, String> environment = new HashMap<>(Map.of(
                "PATH", "/usr/bin",
                "HOME", "/home/mc",
                "MC_POSTGRES_PASSWORD", "s3cret",
                "MINDCONNECT_ENCRYPTION_SECRET_KEY", "0123456789abcdef",
                "OPENAI_API_KEY", "sk-test",
                "LC_ALL", "de_CH.UTF-8",
                "https_proxy", "http://proxy:3128",
                "DOCKER_HOST", "unix:///run/podman/podman.sock"));

        InheritedEnvironment.standard().trim(environment);

        assertThat(environment).containsOnlyKeys("PATH", "HOME", "LC_ALL", "https_proxy", "DOCKER_HOST");
    }

    @Test
    void windows_spellings_count_as_the_same_name() {
        InheritedEnvironment inherited = InheritedEnvironment.standard();
        assertThat(inherited.kept("Path")).isTrue();
        assertThat(inherited.kept("SystemRoot")).isTrue();
        assertThat(inherited.kept("ProgramFiles(x86)")).isTrue();
        assertThat(inherited.kept("Tavily_Api_Key")).isFalse();
    }

    @Test
    void the_names_an_operator_lets_through_are_kept_too() {
        Map<String, String> environment = new HashMap<>(Map.of(
                "PATH", "/usr/bin", "GH_TOKEN", "ghp-test", "OPENAI_API_KEY", "sk-test"));

        InheritedEnvironment.of(List.of("gh_token")).trim(environment);

        assertThat(environment).containsOnlyKeys("PATH", "GH_TOKEN");
    }
}
