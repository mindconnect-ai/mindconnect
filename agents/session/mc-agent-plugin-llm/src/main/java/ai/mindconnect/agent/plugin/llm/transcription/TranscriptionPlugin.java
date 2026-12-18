package ai.mindconnect.agent.plugin.llm.transcription;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * Provides the {@link TranscriptionService} where the runtime has a task queue and a file store, and teaches the
 * queue its task type when work starts, so that a job queued before a restart is run after it.
 */
public final class TranscriptionPlugin implements Plugin {

    private PluginRegistry registry;
    private DefaultTranscriptionService made;

    @Override
    public String name() {
        return "transcription";
    }

    @Override
    public void install(PluginRegistry registry) {
        this.registry = registry;
        registry.after(RegistryHook.START, RegistryHook.working(this::takeUpWork));
        registry.provide(TranscriptionService.class, this::service);
    }

    private void takeUpWork() {
        if (registry.provides(TaskQueue.class) && registry.provides(FileStore.class)) {
            service().registerWorker();
        }
    }

    private synchronized DefaultTranscriptionService service() {
        if (made == null) {
            made = new DefaultTranscriptionService(registry.get(TaskQueue.class), registry.get(FileStore.class),
                    registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local),
                    registry.get(ObjectMapper.class), registry);
        }
        return made;
    }
}
