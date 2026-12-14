package ai.mindconnect.agent.api.service.session.attachment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.session.port.out.ToolActivation;

/**
 * The tools an attached file switches on for its session, kept on the session so they survive restarts: an image
 * {@code view_attachment}, which shows it with the next message only and asks for it again afterwards; a document
 * {@code vector_search}, a PDF {@code view_attachment} as well; a file with a copy on disk {@code file_read} and
 * {@code file_list}, so the prompt's "open it by that path" is advice the agent can follow. Without tool activation in
 * the runtime nothing is switched on.
 */
final class AttachmentToolActivationService {

    private final ManagementRuntime runtime;

    AttachmentToolActivationService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** @param copy the file's copy on disk, where it has one: the file tools reach it there */
    void switchOn(ManagedSessionHandle session, SessionAttachment attached, Optional<Path> copy) {
        List<String> tools = new ArrayList<>();
        if (attached.isImage()) {
            tools.add(AttachmentPlugin.VIEW_TOOL);
        } else {
            tools.add("vector_search");
            if (attached.isPdf()) tools.add(AttachmentPlugin.VIEW_TOOL);
        }
        if (copy.isPresent()) tools.addAll(List.of("file_read", "file_list"));
        toolActivation().ifPresent(activation -> activation.activate(session.sessionId(), tools));
    }

    private Optional<ToolActivation> toolActivation() {
        return runtime.find(ToolActivation.class);
    }
}
