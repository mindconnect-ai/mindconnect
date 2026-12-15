package ai.mindconnect.agent.starter.session;

import org.springframework.context.SmartLifecycle;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;

/**
 * Starts the runtime once every bean of the context is made — its plugins prepare, the data migrated and the
 * tools bound to their providers, which are made with the application's own beans; then the turns an earlier
 * process left run. Before the web server takes a request: Spring Boot starts it in a later phase.
 */
final class RuntimeStart implements SmartLifecycle {

    /** Ahead of the embedded web server, which Spring Boot starts at {@code Integer.MAX_VALUE - 2048}. */
    static final int PHASE = Integer.MAX_VALUE - 4096;

    private final LocalManagementRuntime runtime;
    private volatile boolean running;

    RuntimeStart(LocalManagementRuntime runtime) {
        this.runtime = runtime;
    }

    @Override
    public void start() {
        runtime.start();
        running = true;
    }

    /** The work ends when the runtime closes, with the context. */
    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }
}
