package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class ClipboardImageReaderTest {

    private static final Path TARGET = Path.of("/tmp/shot.png");

    @Test
    void each_system_is_asked_with_what_it_has() {
        assertThat(new ClipboardImageReader("Mac OS X").command(TARGET)).startsWith("osascript")
                .anyMatch(part -> part.contains("POSIX file \"/tmp/shot.png\""));
        assertThat(new ClipboardImageReader("Windows 11").command(TARGET)).startsWith("powershell")
                .anyMatch(part -> part.contains("$image.Save('/tmp/shot.png')"));
        assertThat(new ClipboardImageReader("Linux").command(TARGET)).startsWith("sh", "-c")
                .endsWith("/tmp/shot.png").anyMatch(part -> part.contains("wl-paste") && part.contains("xclip"));
    }
}
