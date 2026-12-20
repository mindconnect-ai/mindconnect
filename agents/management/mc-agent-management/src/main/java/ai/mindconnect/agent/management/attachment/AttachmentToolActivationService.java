package ai.mindconnect.agent.management.attachment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The tools an attached file switches on for its session, kept on the session so they survive restarts: an image
 * {@code view_attachment}, which shows it with the next message only and asks for it again afterwards; a document in
 * the search index {@code vector_search}, a PDF {@code view_attachment} as well; a file with a copy on disk
 * {@code file_read} and {@code file_list}, a document with one the document tools too, so the prompt's "open it by
 * that path" is advice the agent can follow. Without tool activation in the runtime nothing is switched on.
 */
final class AttachmentToolActivationService {

    /** The document tools the prompt names for a PDF or Word file on disk. */
    private static final List<String> DOCUMENT_TOOLS =
            List.of("document_outline", "document_sections", "document_read", "document_grep");

    private final PluginRegistry registry;

    AttachmentToolActivationService(PluginRegistry registry) {
        this.registry = registry;
    }

    /** @param copy the file's copy on disk, where it has one: the file tools reach it there */
    void switchOn(SessionId sessionId, SessionAttachment attached, Optional<Path> copy) {
        List<String> tools = new ArrayList<>();
        if (attached.isImage()) {
            tools.add(AttachmentPlugin.VIEW_TOOL);
        } else {
            if (attached.indexed()) tools.add("vector_search");
            if (attached.isPdf()) tools.add(AttachmentPlugin.VIEW_TOOL);
        }
        if (copy.isPresent()) tools.addAll(List.of("file_read", "file_list"));
        if (copy.isPresent() && !attached.isImage()) tools.addAll(DOCUMENT_TOOLS);
        registry.find(ToolActivation.class).ifPresent(activation -> activation.activate(sessionId, tools));
    }
}
