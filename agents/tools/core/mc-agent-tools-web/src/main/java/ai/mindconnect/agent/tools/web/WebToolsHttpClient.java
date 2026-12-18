package ai.mindconnect.agent.tools.web;

import okhttp3.OkHttpClient;

import java.util.concurrent.TimeUnit;

/**
 * One {@link OkHttpClient} with bounded timeouts for the web tools, built here
 * because the host's streaming client has no read timeout and a hanging fetch
 * would stall the agent.
 */
final class WebToolsHttpClient {

    private WebToolsHttpClient() {}

    private static final OkHttpClient INSTANCE = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build();

    static OkHttpClient get() { return INSTANCE; }
}
