package ai.mindconnect.common.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ContainerRuntimeTest {

    @TempDir
    Path dir;

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void a_configured_binary_counts_when_it_answers_its_version() throws IOException {
        Path answering = script("answering", 0);
        Path failing = script("failing", 1);

        assertThat(ContainerRuntime.detect(answering.toString())).contains(answering.toString());
        assertThat(ContainerRuntime.detect(failing.toString())).isEmpty();
        assertThat(ContainerRuntime.detect(dir.resolve("missing").toString())).isEmpty();
    }

    private Path script(String name, int exitCode) throws IOException {
        Path script = dir.resolve(name);
        Files.writeString(script, "#!/bin/sh\nexit " + exitCode + "\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
        return script;
    }
}
