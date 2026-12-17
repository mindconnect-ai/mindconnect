package ai.mindconnect.agent.plugin.memory;

import ai.mindconnect.agent.session.domain.WorkingMemory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.Session;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.agent.session.service.InstructionRenderer;
import ai.mindconnect.agent.session.service.StoredTurnJournal;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * Memory: keeps what the model is sent within its context. It works on the
 * request of one model call and never on the session, so nothing is lost and a
 * different strategy ({@link MemoryConfig}) can be tried on the same history.
 * Turns are left out whole, so a tool call never loses its result.
 */
public final class MemoryPlugin implements Plugin {

    /** The key in an agent's metadata that holds its memory settings. */
    public static final String MEMORY = "memory";

    /** The plugin's name, and the {@link ModelCall#purpose()} of the summaries it asks for. */
    static final String NAME = "memory";

    private static final Logger LOG = LoggerFactory.getLogger(MemoryPlugin.class);

    /** The window assumed for a model whose gateway does not know it. */
    private static final int DEFAULT_CONTEXT_WINDOW_TOKENS = 128_000;

    private Supplier<SummaryStore> summaries;

    /**
     * Refuses a memory setting no turn could run with, so it fails when it is saved
     * instead of in the agent's next turn.
     *
     * @throws IllegalArgumentException for a strategy, a pruning or a summary placement there is
     *         none of, and for a key that is no memory setting
     */
    public static void check(Map<String, Object> setting) {
        MemoryConfig.checked(setting);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void install(PluginRegistry registry) {
        // A summary is kept with its session, wherever the sessions are kept: a resumed session finds it.
        registry.provideDefault(SummaryStore.class, () -> new SessionSummaryStore(registry.supplier(SessionStore.class)));
        summaries = registry.supplier(SummaryStore.class);
        ConversationSummarizer summarizer = new ConversationSummarizer(registry,
                () -> registry.find(BackgroundModel.class));
        Supplier<SessionStore> sessions = registry.supplier(SessionStore.class);
        registry.provide(MemoryCompaction.class, () -> sessionId -> compact(registry, sessions.get(), sessionId, summarizer));
        registry.provide(MemoryInspection.class, () -> sessionId -> inspect(registry, sessionId, summarizer));
        registry.before(SessionHook.MODEL_CALL, call -> BeforeOutcome.proceed(call.with(fitted(call,
                registry.get(TokenCounter.class), registry.get(ModelGateway.class), summarizer,
                // Kept on the message, so the result is shown as this note from now on.
                (message, note) -> sessions.get().updateMessageMetadata(call.context().session().id(), message.id(),
                        metadata -> {
                            Map<String, Object> changed = new HashMap<>(metadata);
                            changed.put(SessionStore.COMPRESSED, note);
                            return changed;
                        })))));
    }

    private int compact(PluginRegistry registry, SessionStore sessionStore, SessionId sessionId,
                        ConversationSummarizer summarizer) {
        Session session = sessionStore.findById(sessionId).orElseThrow(() ->
                new NotFoundException("There is no session " + sessionId.value()));
        if (session.agent() == null
                || MemoryConfig.of(session.agent()).strategy() != MemoryConfig.Strategy.COMPACT) {
            return 0;
        }
        Optional<ConversationSummary> summary = summaries.get().findBySessionId(sessionId);
        List<TurnMessage> open = after(summary, historyOf(sessionStore, sessionId));
        // The last turn stays as said: what follows a summary needs something to follow.
        List<TurnMessage> left = open.subList(0, firstTurnWhere(open, from -> true));
        if (left.isEmpty()) {
            return 0;
        }
        summaries.get().save(sessionId, new ConversationSummary(
                summarizer.summarize(new AgentContext(session, session.agent(), null), "compaction-" + UUID.randomUUID(),
                        effectiveSettings(registry, session, session.agent()), summary, left),
                left.get(left.size() - 1).id()));
        return left.size();
    }

    /**
     * What of a history goes to the model: the summary there is, the
     * messages that are sent, and the ones that have to be summarised first
     * because they no longer fit.
     */
    private record Fit(Optional<ConversationSummary> summary, List<TurnMessage> sent, List<TurnMessage> toSummarise) { }

    /**
     * The conversation of one session as memory fits it: its agent and how that wants
     * it kept, the model it goes to, the model that summarises it, and what was said.
     */
    private record Conversation(SessionId sessionId, AgentDefinition agent, MemoryConfig config,
                                ModelSettings settings, ModelSettings summarizing, List<TurnMessage> said) { }

    private LlmPrompt fitted(ModelCall call, TokenCounter counter, ModelGateway model,
                                ConversationSummarizer summarizer, BiConsumer<TurnMessage, String> remember) {
        LlmPrompt prompt = call.prompt();
        // A title or a summary asked on the side is no conversation of the agent's to fit.
        if (!ModelCall.TURN.equals(call.purpose())) {
            return prompt;
        }
        MemoryConfig config = MemoryConfig.of(call.context().agent()).in(call.context().session());
        if (config.strategy() == MemoryConfig.Strategy.FULL) {
            return prompt;
        }
        Fit fit = fit(new Conversation(call.context().session().id(), call.context().agent(), config,
                        prompt.modelSettings(), summarizer.settings(prompt.modelSettings()), prompt.history()),
                counter, model, remember);
        Optional<ConversationSummary> summary = fit.summary();
        if (!fit.toSummarise().isEmpty()) {
            List<TurnMessage> left = fit.toSummarise();
            try {
                summary = Optional.of(new ConversationSummary(
                        summarizer.summarize(call.context(), call.context().turnId().value(), prompt.modelSettings(),
                                summary, left),
                        left.get(left.size() - 1).id()));
                summaries.get().save(call.context().session().id(), summary.get());
            } catch (RuntimeException e) {
                // A summary is no reason to fail the turn: this round leaves out what does not fit, as a
                // window does, and a later round summarises it.
                LOG.warn("Summarising the history of session {} failed; this round leaves out what does not fit: {}",
                        call.context().session().id().value(), e.toString());
            }
        }
        return placed(prompt, fit.sent(), summary, config.summaryPlacement());
    }

    /** Decides and changes nothing, except through {@code remember}: summarising is the caller's. */
    private Fit fit(Conversation conversation, TokenCounter counter, ModelGateway model,
                    BiConsumer<TurnMessage, String> remember) {
        MemoryConfig config = conversation.config();
        List<TurnMessage> said = conversation.said();
        if (config.strategy() == MemoryConfig.Strategy.FULL) {
            return new Fit(Optional.empty(), said, List.of());
        }
        if (config.strategy() == MemoryConfig.Strategy.NONE) {
            return new Fit(Optional.empty(), said.subList(firstTurnWhere(said, from -> true), said.size()),
                    List.of());
        }
        int budget = budget(config, model, conversation.settings());
        boolean compact = config.strategy() == MemoryConfig.Strategy.COMPACT;
        Optional<ConversationSummary> summary = compact ? summaries.get().findBySessionId(conversation.sessionId()) : Optional.empty();

        ToolResultTrimmer trimmer = new ToolResultTrimmer(counter, remember);
        List<TurnMessage> open = after(summary, said);
        List<TurnMessage> messages = switch (config.toolResultPruning()) {
            case WHEN_FULL -> trimmer.whenFull(open, budget, config.keepRecentToolResults());
            case AFTER_TURN -> trimmer.afterTurn(open, config.keepRecentToolTokens());
            case OFF -> trimmer.asNoted(open);
        };
        List<TurnMessage> toSummarise = List.of();
        if (counter.count(messages) > budget) {
            // Half the budget stays as said: a summary that leaves no room for what follows it helps nobody.
            int room = compact ? budget / 2 : budget;
            List<TurnMessage> counted = messages;
            int kept = firstTurnWhere(counted, from -> counter.count(counted.subList(from, counted.size())) > room);
            if (compact && kept > 0) {
                // At most a budget's worth of the summarising model is summarised: a history that grew under
                // another strategy is more than it reads, and what is older still is left out as a window leaves it.
                int summarisable = budget(config, model, conversation.summarizing());
                List<TurnMessage> left = messages.subList(0, kept);
                int from = firstTurnWhere(left,
                        start -> counter.count(left.subList(start, left.size())) > summarisable);
                toSummarise = List.copyOf(left.subList(from, left.size()));
            }
            messages = messages.subList(kept, messages.size());
        }
        if (messages.size() > config.maxMessages()) {
            List<TurnMessage> counted = messages;
            messages = messages.subList(
                    firstTurnWhere(counted, from -> counted.size() - from > config.maxMessages()), messages.size());
        }
        return new Fit(summary, messages, toSummarise);
    }

    /** The share of {@code settings}' context window the conversation may take. */
    private static int budget(MemoryConfig config, ModelGateway model, ModelSettings settings) {
        return (int) (config.maxConversationRatio()
                * model.contextWindowTokens(settings).orElse(DEFAULT_CONTEXT_WINDOW_TOKENS));
    }

    private WorkingMemory inspect(PluginRegistry registry, SessionId sessionId, ConversationSummarizer summarizer) {
        Session session = registry.get(SessionStore.class).findById(sessionId).orElseThrow(() ->
                new NotFoundException("There is no session " + sessionId.value()));
        AgentDefinition agent = session.agent();
        if (agent == null) {
            throw new IllegalArgumentException("Session " + sessionId.value() + " has no agent");
        }
        TokenCounter counter = registry.get(TokenCounter.class);
        ModelGateway model = registry.get(ModelGateway.class);
        // As a turn renders them for a model call; no turn is underway, so the context names none.
        InstructionRenderer renderer = new InstructionRenderer(registry.get(PromptRenderer.class),
                () -> registry.all(PromptVariableProvider.class));
        String instructions = registry.run(SessionHook.INSTRUCTIONS, new AgentContext(session, agent, null),
                renderer::render);

        // As the other plugins hand them to the model, before memory fits them.
        List<MessageAsSent> views = registry.all(MessageAsSent.class);
        List<TurnMessage> said = historyOf(registry.get(SessionStore.class), sessionId).stream().map(message -> {
            TurnMessage asSent = message;
            for (MessageAsSent view : views) {
                asSent = view.of(asSent, session);
            }
            return asSent;
        }).toList();
        ModelSettings settings = effectiveSettings(registry, session, agent);
        Fit fit = fit(new Conversation(sessionId, agent, MemoryConfig.of(agent).in(session), settings,
                summarizer.settings(settings), said), counter, model, (message, note) -> { });
        // What would be summarised first is not sent as said either.
        Map<String, TurnMessage> sent = new HashMap<>();
        fit.sent().forEach(message -> sent.put(message.id(), message));
        List<WorkingMemory.Entry> entries = said.stream().map(message -> {
            TurnMessage asSent = sent.get(message.id());
            boolean shortened = asSent != null && !asSent.text().equals(message.text());
            return new WorkingMemory.Entry(message, asSent != null, shortened ? asSent.text() : null,
                    counter.count(asSent != null ? asSent.text() : message.text()));
        }).toList();
        Optional<String> summary = fit.summary().map(ConversationSummary::text);
        int instructionTokens = counter.count(instructions);
        return new WorkingMemory(instructions, instructionTokens, summary, entries,
                instructionTokens + summary.map(counter::count).orElse(0) + counter.count(fit.sent()),
                model.contextWindowTokens(settings));
    }

    /** The model a turn of {@code session} runs on: the agent's settings over the resolvers' layers, as the turn takes them. */
    private static ModelSettings effectiveSettings(PluginRegistry registry, Session session, AgentDefinition agent) {
        return ModelSettingsResolver.effective(agent.modelSettings(), session, registry.all(ModelSettingsResolver.class));
    }

    /** The session's messages as a turn loads them ({@link StoredTurnJournal#load}): what memory fits is what a turn would send. */
    private static List<TurnMessage> historyOf(SessionStore sessionStore, SessionId sessionId) {
        return new StoredTurnJournal(sessionStore, sessionId, () -> false).load();
    }

    /** What the summary does not cover; everything, when there is none or its last message is not in the history. */
    private static List<TurnMessage> after(Optional<ConversationSummary> summary, List<TurnMessage> messages) {
        return summary.map(covered -> {
            for (int i = 0; i < messages.size(); i++) {
                if (covered.throughMessageId().equals(messages.get(i).id())) {
                    return messages.subList(i + 1, messages.size());
                }
            }
            return messages;
        }).orElse(messages);
    }

    /**
     * Where the newest turns begin that are not too much: going back from
     * the end, the start of the last turn before {@code tooMuch} says so of
     * a start. Never past the start of the last turn — the turn underway is
     * sent whole, whatever it takes — and 0 for a history without a turn.
     */
    private static int firstTurnWhere(List<TurnMessage> messages, IntPredicate tooMuch) {
        int kept = -1;
        for (int i : TurnHistory.turnStarts(messages).reversed()) {
            if (kept >= 0 && tooMuch.test(i)) {
                break;
            }
            kept = i;
        }
        return Math.max(kept, 0);
    }

    private static LlmPrompt placed(LlmPrompt prompt, List<TurnMessage> messages,
                                       Optional<ConversationSummary> summary, MemoryConfig.SummaryPlacement placement) {
        String instructions = prompt.instructions();
        List<TurnMessage> sent = new ArrayList<>(messages);
        if (summary.isPresent() && placement == MemoryConfig.SummaryPlacement.SYSTEM_PROMPT) {
            instructions += "\n\n## Earlier conversation (summarized)\n\n" + summary.get().text();
        } else if (summary.isPresent()) {
            sent.add(0, TurnMessage.user(List.of(new ContentPart.Text(
                    "This session is being continued from a previous conversation that ran out of context. "
                            + "The summary below covers the earlier portion of the conversation.\n\nSummary:\n"
                            + summary.get().text()))));
        }
        return prompt.withInstructions(instructions).withHistory(sent);
    }
}
