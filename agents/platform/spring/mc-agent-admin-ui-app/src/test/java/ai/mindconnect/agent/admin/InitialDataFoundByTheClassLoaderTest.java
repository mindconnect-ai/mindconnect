package ai.mindconnect.agent.admin;

import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * On the app's real class path — its own seeds in a directory, the shared ones in the mc-agent-seeds jar — the
 * class loader finds the same initial data as Spring's pattern resolver: the same entries in the same order with
 * the same content, for every pattern the app reads.
 */
class InitialDataFoundByTheClassLoaderTest {

    @ParameterizedTest
    @ValueSource(strings = {"classpath*:initial-data/llm-configs/*.json", "classpath*:initial-data/agent-definitions/*.json",
            "classpath*:initial-data/skills/*.md", "classpath*:initial-data/workflows/*.json",
            "classpath*:initial-data/registries/*.json", "classpath:initial-data/mcp-servers/*.json",
            "classpath*:initial-data/mcp-servers/*.json", "classpath*:initial-data/none/*.json"})
    void the_class_loader_finds_what_springs_resolver_finds(String pattern) {
        List<InitialData> bySpring = InitialDataPatternResolver.resolve(pattern);
        List<InitialData> byClassLoader = InitialData.onClasspath(pattern);

        assertThat(byClassLoader).extracting(InitialData::name)
                .containsExactlyElementsOf(bySpring.stream().map(InitialData::name).toList());
        assertThat(byClassLoader.stream().map(InitialDataFoundByTheClassLoaderTest::content).toList())
                .isEqualTo(bySpring.stream().map(InitialDataFoundByTheClassLoaderTest::content).toList());
    }

    private static String content(InitialData entry) {
        try (InputStream in = entry.open()) {
            return new String(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
