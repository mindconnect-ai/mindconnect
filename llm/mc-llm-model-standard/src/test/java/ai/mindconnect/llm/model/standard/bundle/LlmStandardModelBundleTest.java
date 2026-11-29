package ai.mindconnect.llm.model.standard.bundle;

import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.anthropic.ClaudeChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiCompatibleChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiResponsesChatModel;
import com.sun.net.httpserver.HttpServer;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;

class LlmStandardModelBundleTest {

    private final LlmStandardModelBundle standard = new LlmStandardModelBundle(new OkHttpClient(), TestJson.MAPPER);

    @Test
    void everyProviderHasAChatModel() {
        assertThat(standard.chatModel()).containsOnlyKeys(everyStandardProvider());
    }

    @Test
    void openAiSpeaksTheResponsesApiAndAProviderWithoutItsOwnProtocolTheCompatibleOne() {
        assertThat(standard.chatModel().get(StandardLlmModelProviderId.OPENAI.id())).isInstanceOf(OpenAiResponsesChatModel.class);
        assertThat(standard.chatModel().get(StandardLlmModelProviderId.ANTHROPIC.id())).isInstanceOf(ClaudeChatModel.class);
        assertThat(standard.chatModel().get(StandardLlmModelProviderId.LM_STUDIO.id())).isInstanceOf(OpenAiCompatibleChatModel.class);
    }

    @Test
    void closeShutsTheClientDown() {
        OkHttpClient http = new OkHttpClient();
        LlmStandardModelBundle own = new LlmStandardModelBundle(http, TestJson.MAPPER);

        own.close();

        assertThat(http.dispatcher().executorService().isShutdown()).isTrue();
    }

    @Test
    void closeWaitsForTheCallUnderWayAndLeavesNoConnectionBehind() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("ok".getBytes());
            exchange.close();
        });
        server.start();
        try {
            OkHttpClient http = new OkHttpClient();
            CountDownLatch answered = new CountDownLatch(1);
            http.newCall(new Request.Builder().url("http://127.0.0.1:" + server.getAddress().getPort() + "/").build())
                    .enqueue(new Callback() {
                        @Override
                        public void onFailure(Call call, IOException e) {
                        }

                        @Override
                        public void onResponse(Call call, Response response) {
                            response.close();
                            answered.countDown();
                        }
                    });

            new LlmStandardModelBundle(http, TestJson.MAPPER).close();

            assertThat(answered.getCount()).isZero();
            assertThat(http.dispatcher().executorService().isTerminated()).isTrue();
            assertThat(http.connectionPool().connectionCount()).isZero();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void createNeedsNothingFromTheCaller() {
        try (LlmStandardModelBundle created = LlmStandardModelBundle.create()) {
            assertThat(created.chatModel()).containsOnlyKeys(everyStandardProvider());
        }
    }

    private static LlmModelProviderId[] everyStandardProvider() {
        return Arrays.stream(StandardLlmModelProviderId.values()).map(StandardLlmModelProviderId::id)
                .toArray(LlmModelProviderId[]::new);
    }
}
