package ai.mindconnect.agent.plugin.memory;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SideModelCall;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Asks the model for a summary of the part of a conversation that no longer
 * fits. The conversation goes out as one text, not as its messages: a tool
 * call without the tools it names is something no provider accepts.
 *
 * <p>Asked through the session's {@link SessionHook#MODEL_CALL} hooks like every round of a turn:
 * the conversation is what the user said, and a hook that keeps personal data from the model has to
 * see it.
 */
final class ConversationSummarizer {

    private static final String INSTRUCTIONS = """
            Summarise the conversation below so that it can be continued by someone who has not read it. \
            Keep what the user wants, what was decided, what was found out and what is still open. \
            Keep names, numbers and file paths exactly. Answer with the summary only.""";

    private final PluginRegistry registry;
    private final Supplier<Optional<BackgroundModel>> background;

    /** @param registry where the model and the hooks around it are found */
    ConversationSummarizer(PluginRegistry registry, Supplier<Optional<BackgroundModel>> background) {
        this.registry = registry;
        this.background = background;
    }

    /** The model that writes the summary: the one the assembly names for such tasks, else {@code agentsOwn}. */
    ModelSettings settings(ModelSettings agentsOwn) {
        return background.get().map(BackgroundModel::settings).orElse(agentsOwn);
    }

    /**
     * @param context   for whom the summary is made, and in which turn, if any
     * @param turnId the id the model is asked under: the turn's, so a cancel of the turn
     *                  ends the summarising too
     * @param settings the model that summarises where the assembly names none for such tasks — the agent's own
     * @param earlier  the summary so far, which the new one has to contain
     * @throws IllegalStateException for an answer that was cut off, by the output limit or a cancel of
     *         the turn, or that is empty: half a summary kept would stand for what it left out for good
     */
    String summarize(AgentContext context, String turnId, ModelSettings settings,
                     Optional<ConversationSummary> earlier, List<TurnMessage> messages) {
        String conversation = earlier.map(summary -> "Summary of what came before:\n" + summary.text() + "\n\n")
                .orElse("")
                + messages.stream()
                        .filter(message -> !message.text().isBlank())
                        .map(message -> message.type().name().toLowerCase(Locale.ROOT) + ": " + message.text())
                        .collect(Collectors.joining("\n\n"));
        LlmPrompt prompt = new LlmPrompt(settings(settings),
                INSTRUCTIONS, List.of(), null, List.of(TurnMessage.user(List.of(new ContentPart.Text(conversation)))));
        LlmAnswer answer = SideModelCall.answer(registry, context, prompt, MemoryPlugin.NAME, turnId);
        String summary = SideModelCall.text(answer).strip();
        if (answer.truncated() || summary.isEmpty()) {
            throw new IllegalStateException(answer.truncated() ? "The summary was cut off" : "The summary is empty");
        }
        return summary;
    }
}
