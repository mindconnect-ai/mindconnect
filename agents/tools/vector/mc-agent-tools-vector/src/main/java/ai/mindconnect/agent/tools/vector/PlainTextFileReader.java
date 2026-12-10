package ai.mindconnect.agent.tools.vector;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * A file read as UTF-8 text, whatever its type: the last link of the chain
 * {@code vector_ingest_file} reads with, so markdown and text files are read
 * everywhere and a document a reader before it does not claim still yields
 * what text it holds.
 */
final class PlainTextFileReader implements DocumentTextReader {

    @Override
    public boolean canRead(String contentType) {
        return true;
    }

    @Override
    public Optional<String> read(String url, String contentType, InputStream body) throws IOException {
        return Optional.of(new String(body.readAllBytes(), StandardCharsets.UTF_8));
    }
}
