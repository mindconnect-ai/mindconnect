package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.ui.route.LlmConfigTestRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.api.service.LlmConfigTestService;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

/**
 * Body of the "Test LLM config" dialog. The controller answers the same dialog
 * with the result, the form still mounted, so the admin can re-send a tweaked message.
 */
public final class LlmConfigTestComponent implements UiComponent {

    private final LlmConfig config;
    private final LlmConfigType type;
    private final String previousMessage;
    private final LlmConfigTestService.Result result;

    /**
     * @param type for an alias, the type of the config it points at: the test
     *             lands there, so the dialog offers what that one needs
     */
    public LlmConfigTestComponent(LlmConfig config,
                                   LlmConfigType type,
                                   String previousMessage,
                                   LlmConfigTestService.Result result) {
        this.config = config;
        this.type = type;
        this.previousMessage = previousMessage;
        this.result = result;
    }

    @Override
    public String id() { return "llm-test-" + config.id().value(); }

    public String title() { return "Test " + config.name(); }

    @Override
    public UiNode render() {
        if (type == LlmConfigType.SPEECH_TO_TEXT) {
            return renderTranscription();
        }
        if (type == LlmConfigType.TEXT_TO_SPEECH) {
            return renderSpeech();
        }
        boolean embedding = type == LlmConfigType.EMBEDDING;
        var form = UiForm.of(id(), null)
                .field(UiField.textarea("message", embedding ? "Text" : "Message",
                                previousMessage == null ? "" : previousMessage)
                        .asEditable().asRequired()
                        .hint(embedding
                                ? "Embedded into a vector — the result shows dimension and first values."
                                : "Sent as a single user-turn (no system prompt, no tools)."))
                .action(UiAction.primary("send", embedding ? "Embed" : "Send").icon("send")
                        .onClick(LlmConfigTestRoutes.runTest(id(), config.id().value())))
                // Close only removes the overlay, so the page state behind it survives.
                .action(UiAction.secondary("close", "Close").icon("close")
                        .onClick(DialogPatch.close(LlmConfigTestUiService.DIALOG_ID)));

        var stack = UiStack.of(id() + "-stack").child(form);
        if (result != null) stack.child(renderResult());
        return stack;
    }

    /** A drop zone instead of a textarea, and no Send button: choosing the file is the action. */
    private UiNode renderTranscription() {
        var upload = ai.mindconnect.ui.model.UiUpload.of(id() + "-audio", "Recording")
                // Fixed part name — the node id carries the config's uuid.
                .name("audio")
                .accept("audio/*,video/webm,.webm,.wav,.mp3,.m4a,.ogg,.flac")
                .buttonLabel("Choose a recording")
                .dropText("Drop an audio file here or")
                .hint("Sent to the transcription endpoint as it is — the transcript comes back below. "
                        + "WebM, WAV, MP3, M4A, OGG and FLAC all work.")
                .uploadTo("/admin/api/llm-configs/" + config.id().value() + "/test-audio");

        // Recording runs in the browser (audio-recorder.js) and posts to the drop zone's endpoint;
        // without a microphone the drop zone still works.
        var record = ai.mindconnect.ui.model.UiTrigger.invoke("mc-record-audio");
        record.setUrl("/admin/api/llm-configs/" + config.id().value() + "/test-audio");

        var actions = UiForm.of(id(), null)
                .action(UiAction.primary("record", "Record").icon("mic").onClick(record))
                .action(UiAction.secondary("close", "Close").icon("close")
                        .onClick(DialogPatch.close(LlmConfigTestUiService.DIALOG_ID)));

        var stack = UiStack.of(id() + "-stack")
                .child(upload)
                .child(actions)
                .child(UiText.of(id() + "-record-status", "Or speak: Record starts, Stop transcribes.")
                        .<UiText>withCssClass("llm-record-status"));
        if (result != null) stack.child(renderResult());
        return stack;
    }

    /**
     * A text and a Speak button whose trigger runs in the browser (the handler
     * in speech-test.js): it posts the text, plays the audio that comes back and
     * writes the meta line below; a failure comes back as this dialog with the error.
     */
    private UiNode renderSpeech() {
        var speak = ai.mindconnect.ui.model.UiTrigger.invoke("mc-test-speech", id());
        speak.setUrl("/admin/api/llm-configs/" + config.id().value() + "/test-speech");
        var form = UiForm.of(id(), null)
                .field(UiField.textarea("message", "Text",
                                previousMessage == null ? "Hallo, so klinge ich. Klappt die Sprachausgabe?"
                                        : previousMessage)
                        .asEditable().asRequired()
                        .hint("Spoken with the config's model and voice — the audio plays right here."))
                .action(UiAction.primary("speak", "Speak").icon("volume-2").onClick(speak))
                .action(UiAction.secondary("close", "Close").icon("close")
                        .onClick(DialogPatch.close(LlmConfigTestUiService.DIALOG_ID)));
        var stack = UiStack.of(id() + "-stack")
                .child(form)
                .child(UiText.of(id() + "-speech-status", "Speak sends the text and plays the answer.")
                        .<UiText>withCssClass("llm-speech-status"));
        if (result != null) stack.child(renderResult());
        return stack;
    }

    /** A transcription reports token counts only when sent: most speech endpoints bill by the minute. */
    private String metaTail() {
        boolean tokens = type != LlmConfigType.SPEECH_TO_TEXT
                || result.inputTokens() > 0 || result.outputTokens() > 0;
        String head = tokens
                ? " · " + result.inputTokens() + " in / " + result.outputTokens() + " out tokens"
                : "";
        if (result.finishReason().isEmpty()) return head;
        return head + " · " + (type == LlmConfigType.SPEECH_TO_TEXT
                ? result.finishReason()
                : "finish=" + result.finishReason());
    }

    private UiNode renderResult() {
        if (result.ok()) {
            String meta = "✓ OK · " + result.durationMs() + " ms" + metaTail();
            String body = result.text() == null || result.text().isEmpty()
                    ? "(empty response)"
                    : result.text();
            return UiStack.of(id() + "-ok")
                    .<UiStack>withCssClass("llm-test-result llm-test-result--ok")
                    .child(UiText.of(id() + "-meta", meta).<UiText>withCssClass("llm-test-meta"))
                    .child(UiText.of(id() + "-body", body).<UiText>withCssClass("llm-test-body"));
        }
        String meta = "✗ Failed · " + result.durationMs() + " ms";
        return UiStack.of(id() + "-err")
                .<UiStack>withCssClass("llm-test-result llm-test-result--err")
                .child(UiText.of(id() + "-meta", meta).<UiText>withCssClass("llm-test-meta"))
                .child(UiText.of(id() + "-body", result.errorMessage()).<UiText>withCssClass("llm-test-body"));
    }
}
