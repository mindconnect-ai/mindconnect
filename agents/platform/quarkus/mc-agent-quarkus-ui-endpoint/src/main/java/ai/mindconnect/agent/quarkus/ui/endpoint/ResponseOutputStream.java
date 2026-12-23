package ai.mindconnect.agent.quarkus.ui.endpoint;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerResponse;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ExecutionException;

/**
 * A blocking stream onto a Vert.x response, for content that writes itself to an
 * {@link OutputStream}. Each write waits until the server took it, so a large file is not held in
 * memory; it is therefore for a worker thread only.
 */
final class ResponseOutputStream extends OutputStream {

    private final HttpServerResponse response;

    ResponseOutputStream(HttpServerResponse response) {
        this.response = response;
    }

    @Override
    public void write(int b) throws IOException {
        write(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        if (length == 0) return;
        try {
            response.write(Buffer.buffer(length).appendBytes(bytes, offset, length))
                    .toCompletionStage().toCompletableFuture().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while writing the response", e);
        } catch (ExecutionException e) {
            throw new IOException("The response could not be written", e.getCause());
        }
    }
}
