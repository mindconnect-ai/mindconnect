package ai.mindconnect.agent.plugin.attachment;

import java.util.ArrayList;
import java.util.Optional;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.plugin.memory.MessageAsSent;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolOffer;
import ai.mindconnect.agent.session.domain.TurnInput;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * Files attached to a session: the model is told what was attached and what
 * was removed, in the user's turn, where the question is.
 *
 * <p>The first user message after a change records it in its own metadata ({@link #ANNOUNCED},
 * {@link #DETACHED}); that record is never rewritten, so read in order it says what the model has
 * been told and the next turn announces only the difference. The wording is made when the model is
 * asked, so the stored text stays what the user typed.
 */
public final class AttachmentPlugin implements Plugin {

    /**
     * The key in a session's metadata that holds its attached files: a list
     * of entries with {@code id}, {@code name}, {@code mediaType},
     * {@code sizeBytes}, {@code path} and {@code indexed}, see {@link Attachment}.
     */
    public static final String ATTACHMENTS = "attachments";

    /** The name of the tool that shows the model an attached file again. */
    public static final String VIEW_TOOL = "view_attachment";

    /** The key in a user message's metadata: the names of the files it announced as attached. */
    public static final String ANNOUNCED = "attachments";

    /** The key in a user message's metadata: the names of the files it announced as removed. */
    public static final String DETACHED = "detached";

    @Override
    public String name() {
        return "attachments";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(PluginTool.class, PluginTool.offered(VIEW_TOOL));
        Supplier<SessionStore> sessions = registry.supplier(SessionStore.class);
        registry.contribute(SessionToolResolver.class,
                (agent, session) -> ToolResolver.of(List.of(new ViewAttachmentTool(session))));
        registry.before(SessionHook.TURN_INPUT, input -> BeforeOutcome.proceed(new TurnInput(input.session(),
                announcing(input, sessions.get().findMessages(input.session().id())))));
        registry.after(SessionHook.INSTRUCTIONS, (context, instructions) ->
                instructions + listing(Attachment.of(context.session())));
        // Offered without the agent naming it: whoever is shown a file once must be able to ask for it again.
        registry.after(SessionHook.TOOL_OFFER, (context, tools) ->
                Attachment.of(context.session()).stream().anyMatch(Attachment::sendableAsPart)
                        ? ToolOffer.adding(tools, ViewAttachmentTool.DEFINITION) : tools);
        registry.before(SessionHook.MODEL_CALL, call -> BeforeOutcome.proceed(call.with(forModel(call))));
        registry.contribute(MessageAsSent.class, (message, session) ->
                message.type() == TurnMessage.Type.USER ? withNotice(message, Attachment.of(session)) : message);
    }

    /** The request with what changed among the attachments since the model was last told. */
    private static TurnRequest announcing(TurnInput input, List<TurnMessage> history) {
        TurnRequest request = input.request();
        TurnMessage message = userMessage(Attachment.of(input.session()), history, request.input(),
                request.metadata());
        return new TurnRequest(request.sessionId(), message.content(), message.metadata());
    }

    /**
     * The user's message as the next turn stores it: the input, the images
     * and PDFs attached since the model was last told, and the record of
     * what the message announces. For whoever shows the message before the
     * turn has written it.
     *
     * @param history what was said in the session so far
     */
    public static TurnMessage userMessage(List<Attachment> attached, List<TurnMessage> history,
                                          List<ContentPart> input, Map<String, Object> inputMetadata) {
        Set<String> told = told(history);
        List<Attachment> fresh = attached.stream().filter(file -> !told.contains(file.name())).toList();
        List<String> gone = told.stream()
                .filter(name -> attached.stream().noneMatch(file -> file.name().equals(name)))
                .toList();
        // A file the caller already sends as a part of its own is not added a second time.
        Set<String> sent = new LinkedHashSet<>();
        input.forEach(part -> fileOf(part).ifPresent(sent::add));
        List<ContentPart> parts = new ArrayList<>(input);
        fresh.stream().filter(Attachment::sendableAsPart).filter(file -> !sent.contains(file.id()))
                .forEach(file -> parts.add(file.part()));
        Map<String, Object> metadata = new LinkedHashMap<>(inputMetadata);
        if (!fresh.isEmpty()) {
            metadata.put(ANNOUNCED, fresh.stream().map(Attachment::name).toList());
        }
        if (!gone.isEmpty()) {
            metadata.put(DETACHED, gone);
        }
        return new TurnMessage(null, null, TurnMessage.Type.USER, parts, List.of(), metadata);
    }

    /** What the model has been told is attached, after reading the history in order. */
    private static Set<String> told(List<TurnMessage> history) {
        Set<String> told = new LinkedHashSet<>();
        for (TurnMessage message : history) {
            if (message.type() == TurnMessage.Type.USER) {
                told.addAll(names(message, ANNOUNCED));
                names(message, DETACHED).forEach(told::remove);
            }
        }
        return told;
    }

    private static List<String> names(TurnMessage message, String key) {
        return message.metadata().get(key) instanceof Collection<?> names
                ? names.stream().map(String::valueOf).toList() : List.of();
    }

    private static Optional<String> fileOf(ContentPart part) {
        MediaSource source = part instanceof ContentPart.Image image ? image.source()
                : part instanceof ContentPart.Document document ? document.source() : null;
        return source instanceof MediaSource.FileId file ? Optional.of(file.fileId())
                : Optional.empty();
    }

    /**
     * Announces the attached files so the model reaches for them instead
     * of claiming it cannot see them. An image is not searched — it goes
     * with its message — so it is listed apart, and only where it lies on
     * disk.
     */
    private static String listing(List<Attachment> attached) {
        List<Attachment> searched = attached.stream().filter(file -> !file.isImage()).toList();
        List<Attachment> images = attached.stream().filter(file -> file.isImage() && file.path() != null).toList();
        if (searched.isEmpty()) {
            return images.isEmpty() ? "" : "\n\n## Attached files" + imagesOnDisk(images);
        }
        StringBuilder text = new StringBuilder("\n\n## Attached files\n"
                + "The user attached these files to this conversation:\n");
        searched.forEach(file -> text.append("- ").append(file.listing()).append('\n'));
        if (searched.stream().anyMatch(file -> file.path() != null)) {
            text.append("A file with a path is a file on disk: open it by that path — `file_read` for "
                    + "text and code, `document_outline`, `document_sections`, `read_document` and "
                    + "`grep_document` for PDF and Word — whenever the exact content, the structure or "
                    + "a passage in context is what the question needs. What the file says as a whole, "
                    + "which sections it has and in which order: open it, never search, because search "
                    + "ranks fragments by similarity and drops the rest. ");
        }
        List<Attachment> indexed = searched.stream().filter(Attachment::indexed).toList();
        if (indexed.size() == searched.size()) {
            text.append("Their content is also indexed for semantic search: `vector_search` with your "
                    + "question (no `store` argument needed) finds passages across all of them, which is "
                    + "the way into a long document and the only way to a file without a path.");
        } else if (!indexed.isEmpty()) {
            text.append("The content of ").append(String.join(", ", indexed.stream().map(Attachment::name).toList()))
                    .append(" is also indexed for semantic search: `vector_search` with your question (no `store` "
                            + "argument needed) finds passages across those, which is the way into a long document. "
                            + "The others are not indexed — `vector_search` does not find them.");
        }
        if (searched.stream().anyMatch(file -> file.path() == null)) {
            text.append(" A file without a path is NOT on the filesystem: `file_read`, `document_outline`, "
                    + "`read_document`, `grep_document` and `bash` cannot open it, and its name is not a path.");
        }
        return text.append(imagesOnDisk(images)).toString();
    }

    /** Where the attached images are, for when the question is about the file rather than the picture. */
    private static String imagesOnDisk(List<Attachment> images) {
        if (images.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder("\nThe images the user attached are shown to you in the "
                + "conversation; each one is also a file on disk:\n");
        images.forEach(image -> text.append("- ").append(image.name()).append(" — `").append(image.path())
                .append("`\n"));
        return text.append("Their content is not indexed — `vector_search` does not find them.").toString();
    }

    private static String howToRead(List<Attachment> files) {
        boolean onDisk = files.stream().anyMatch(file -> file.path() != null);
        boolean searchedOnly = files.stream().anyMatch(file -> file.path() == null);
        boolean anyIndexed = files.stream().anyMatch(Attachment::indexed);
        if (!onDisk) {
            return anyIndexed
                    ? "They are indexed for search. Read their content with vector_search; they are not on the "
                            + "filesystem, so file and document tools cannot open them."
                    : "They are not on the filesystem and not indexed for search, so no tool can open them.";
        }
        return searchedOnly && anyIndexed
                ? "Open a file on disk by its path with the file and document tools; a file without a path is "
                        + "not on the filesystem — read its content with vector_search."
                : "Open a file on disk by its path with the file and document tools.";
    }

    /**
     * The history as the model reads it in this call: a notice ahead of the
     * user's text for what a message announced and what still holds, and
     * after the results of this turn's {@code view_attachment} calls the
     * file each one asked for. Only the request changes; the session keeps
     * what was said.
     */
    private static LlmPrompt forModel(ModelCall call) {
        // A title or a summary asked on the side is told of no attachments.
        if (!ModelCall.TURN.equals(call.purpose())) {
            return call.prompt();
        }
        Session session = call.context().session();
        List<Attachment> attached = Attachment.of(session);
        TurnId turnId = call.context().turnId();
        List<TurnMessage> messages = new ArrayList<>();
        List<TurnMessage> shownAgain = new ArrayList<>();
        Map<String, String> askedFor = new LinkedHashMap<>();
        for (TurnMessage message : call.prompt().history()) {
            boolean ofATool = message.type() == TurnMessage.Type.TOOL_RESULT
                    || message.type() == TurnMessage.Type.TOOL_DISPATCHED;
            if (!ofATool) {
                // After the results of a round, never between them: a provider wants those together.
                messages.addAll(shownAgain);
                shownAgain.clear();
            }
            if (message.type() == TurnMessage.Type.TOOL_CALL) {
                message.toolCalls().stream()
                        .filter(asked -> VIEW_TOOL.equals(asked.tool()))
                        .forEach(asked -> askedFor.put(asked.callId(), String.valueOf(asked.arguments().get("name"))));
            }
            if (message.type() == TurnMessage.Type.TOOL_RESULT && turnId.equals(message.turnId())
                    && !message.failed()) {
                String name = askedFor.get(message.callId().orElse(null));
                attached.stream().filter(file -> file.name().equals(name)).filter(Attachment::sendableAsPart)
                        .findFirst().ifPresent(file -> shownAgain.add(new TurnMessage(null, turnId,
                                TurnMessage.Type.USER, List.of(new ContentPart.Text("[" + file.name() + " — "
                                        + file.kind() + " shown again at the assistant's request]"), file.part()),
                                List.of(), Map.of())));
            }
            messages.add(message.type() == TurnMessage.Type.USER ? withNotice(message, attached) : message);
        }
        messages.addAll(shownAgain);
        LlmPrompt prompt = call.prompt();
        return prompt.withHistory(messages);
    }

    private static TurnMessage withNotice(TurnMessage message, List<Attachment> attached) {
        List<String> removed = names(message, DETACHED).stream()
                .filter(name -> attached.stream().noneMatch(file -> file.name().equals(name)))
                .toList();
        // An image is announced on the message but not in words: its part speaks for it.
        List<Attachment> added = attached.stream()
                .filter(file -> names(message, ANNOUNCED).contains(file.name()))
                .filter(file -> !file.isImage())
                .toList();
        StringBuilder notice = new StringBuilder();
        if (!removed.isEmpty()) {
            notice.append("[System note — removed from this chat: ").append(String.join(", ", removed))
                    .append(" — the content is no longer available. If asked about it, say that the file was "
                            + "removed; do not search for it and do not look it up elsewhere.]\n\n");
        }
        if (!added.isEmpty()) {
            notice.append("[System note — attached to this chat: ")
                    .append(String.join(", ", added.stream().map(Attachment::listing).toList()))
                    .append(". ").append(howToRead(added)).append("]\n\n");
        }
        if (notice.isEmpty()) {
            return message;
        }
        List<ContentPart> content = new ArrayList<>();
        content.add(new ContentPart.Text(notice.toString()));
        content.addAll(message.content());
        return new TurnMessage(message.id(), message.turnId(), message.type(), content, message.toolCalls(),
                message.metadata());
    }
}
