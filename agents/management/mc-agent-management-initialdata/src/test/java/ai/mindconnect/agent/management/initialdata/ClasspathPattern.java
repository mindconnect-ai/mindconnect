package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.initialdata.InitialData;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Resolves a pattern like {@code classpath*:seed-test/agent-definitions/*.json} against the directories of the test
 * class path, as a Spring host resolves it in every jar; enough for seeds a test ships.
 */
final class ClasspathPattern {

    private static final String PREFIX = "classpath*:";

    private ClasspathPattern() {
    }

    static List<InitialData> resolve(String pattern) {
        String path = pattern.startsWith(PREFIX) ? pattern.substring(PREFIX.length()) : pattern;
        int slash = path.lastIndexOf('/');
        String directory = path.substring(0, slash);
        String suffix = path.substring(slash + 1).replace("*", "");
        List<InitialData> entries = new ArrayList<>();
        try {
            for (URL url : Collections.list(ClasspathPattern.class.getClassLoader().getResources(directory))) {
                if (!"file".equals(url.getProtocol())) continue;
                InitialData.fromDirectory(Path.of(url.toURI())).stream()
                        .filter(entry -> entry.name().endsWith(suffix)).forEach(entries::add);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        return entries;
    }
}
