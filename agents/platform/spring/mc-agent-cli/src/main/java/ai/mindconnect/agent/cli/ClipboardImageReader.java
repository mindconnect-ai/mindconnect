package ai.mindconnect.agent.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Takes the image in the system's clipboard as a file, so a screenshot can go into a message by its
 * path as a dropped file does. A terminal passes on pasted text only; the picture is asked of the
 * system with what each one ships or commonly has: AppleScript on macOS, PowerShell on Windows,
 * {@code wl-paste} or {@code xclip} elsewhere.
 */
final class ClipboardImageReader {

    private static final Logger log = LoggerFactory.getLogger(ClipboardImageReader.class);
    private static final long PATIENCE_SECONDS = 5;

    private final String operatingSystem;

    /** @param operatingSystem the system's name as {@code os.name} has it */
    ClipboardImageReader(String operatingSystem) {
        this.operatingSystem = operatingSystem.toLowerCase(Locale.ROOT);
    }

    /** The clipboard's image as a new png file; empty when it holds none or the system's tool is missing. */
    Optional<Path> read() {
        Path target = null;
        try {
            target = Files.createTempFile("mindconnect-clipboard-", ".png");
            Process process = new ProcessBuilder(command(target))
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(PATIENCE_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
            if (!process.isAlive() && process.exitValue() == 0 && Files.size(target) > 0) {
                return Optional.of(target);
            }
        } catch (IOException e) {
            log.debug("No image read from the clipboard", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        discard(target);
        return Optional.empty();
    }

    /** The command that writes the clipboard's image to {@code target} as png and fails without one. */
    List<String> command(Path target) {
        if (operatingSystem.contains("mac")) {
            return List.of("osascript",
                    "-e", "set png to the clipboard as «class PNGf»",
                    "-e", "set target to open for access POSIX file \"" + target + "\" with write permission",
                    "-e", "write png to target",
                    "-e", "close access target");
        }
        if (operatingSystem.contains("win")) {
            return List.of("powershell", "-NoProfile", "-Command",
                    "$image = Get-Clipboard -Format Image; if ($null -eq $image) { exit 1 }; $image.Save('" + target + "')");
        }
        return List.of("sh", "-c", "wl-paste --type image/png > \"$0\" 2>/dev/null"
                + " || xclip -selection clipboard -t image/png -o > \"$0\" 2>/dev/null", target.toString());
    }

    private static void discard(Path target) {
        if (target == null) {
            return;
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            log.debug("An empty clipboard file stays at {}", target, e);
        }
    }
}
