package ai.mindconnect.agent.quarkus.ui.endpoint;

import io.vertx.core.http.HttpServerResponse;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/** An event on its way out when the stream is closed is written before the response ends, never after. */
class VertxUiEventSinkTest {

    @Test
    void closing_waits_for_an_event_that_is_being_written() throws Exception {
        var writing = new CountDownLatch(1);
        var ended = new CountDownLatch(1);
        var endedWhileWriting = new AtomicBoolean();
        var response = (HttpServerResponse) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {HttpServerResponse.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "write" -> {
                        writing.countDown();
                        endedWhileWriting.set(ended.await(300, TimeUnit.MILLISECONDS));
                        yield null;
                    }
                    case "end" -> {
                        ended.countDown();
                        yield null;
                    }
                    case "ended", "closed" -> false;
                    default -> null;
                });
        var sink = new VertxUiEventSink(response);

        Thread writer = new Thread(() -> sink.send("greeting", "hello"));
        writer.start();
        assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
        sink.close();
        writer.join(5_000);

        assertThat(endedWhileWriting).isFalse();
        assertThat(ended.getCount()).isZero();
    }
}
