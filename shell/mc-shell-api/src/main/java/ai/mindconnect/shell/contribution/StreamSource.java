package ai.mindconnect.shell.contribution;

/**
 * What a module sends to the open pages of a viewer while they are open. The shell keeps one connection per
 * browser tab and attaches every source to it, so a module opens no stream of its own.
 */
@FunctionalInterface
public interface StreamSource {

    Attachment attach(ShellViewer viewer, StreamSink page);

    @FunctionalInterface
    interface Attachment {

        void detach();
    }
}
