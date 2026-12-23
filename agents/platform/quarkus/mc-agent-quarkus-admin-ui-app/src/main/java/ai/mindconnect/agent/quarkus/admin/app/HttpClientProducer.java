package ai.mindconnect.agent.quarkus.admin.app;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import okhttp3.OkHttpClient;

import java.util.concurrent.TimeUnit;

/** The HTTP client the admin screens call out with. */
@Singleton
public class HttpClientProducer {

    @Produces
    @Singleton
    OkHttpClient okHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                // No read timeout: a streamed answer may pause for as long as the model thinks.
                .readTimeout(0, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }
}
