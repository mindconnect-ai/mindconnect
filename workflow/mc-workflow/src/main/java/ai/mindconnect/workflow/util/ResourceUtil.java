package ai.mindconnect.workflow.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Classpath and file reads with the JDK alone, so the engine needs no extra library. */
public class ResourceUtil {

    private ResourceUtil() {}

    /**
     * @param resourcePath path relative to classpath root, e.g. {@code /workflows/myflow.json}
     * @throws IllegalArgumentException when the resource does not exist
     */
    public static String readFromClasspath(String resourcePath) {
        try (InputStream is = ResourceUtil.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalArgumentException("Classpath resource not found: " + resourcePath);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read classpath resource: " + resourcePath, e);
        }
    }

    /** Creates parent directories as needed. */
    public static Path writeString(Path path, String content) {
        try {
            Files.createDirectories(path.getParent());
            return Files.writeString(path, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write file: " + path, e);
        }
    }
}
