package ai.mindconnect.agent.management.attachment;

import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The files attached to a session: offers the {@link SessionAttachmentService} on the registry's file store, and
 * takes what a deleted session's attachments left behind along ({@link SessionFileCleanup}); a model reads the files
 * a session's messages refer to through it ({@link SessionMediaReader}). Installed where the runtime has a file
 * store; without it a runtime offers no attachments.
 */
public final class SessionAttachmentPlugin implements Plugin {

    @Override
    public String name() {
        return "session-attachments";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SessionAttachmentService.class, () -> new DefaultSessionAttachmentService(
                registry.get(FileStore.class), registry, VectorStoreUploadSpool.of(registry)));
        registry.contribute(SessionCleanup.class, new SessionFileCleanup(registry));
        registry.decorate(MediaReader.class, fileReader -> new SessionMediaReader(fileReader, registry));
    }
}
