package ai.mindconnect.agent.plugin.memory;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A model that reads 100 tokens, a token per character, and a history of three turns of 40 tokens each. */
class MemoryPluginTest {

    private static final Session SESSION =
            new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.EPOCH);
    private List<TurnMessage> history = HISTORY;

    private static final List<TurnMessage> HISTORY = List.of(
            said("m1", TurnMessage.Type.USER, "first question ...."),
            said("m2", TurnMessage.Type.ASSISTANT, "first answer ......."),
            said("m3", TurnMessage.Type.USER, "second question ..."),
            said("m4", TurnMessage.Type.ASSISTANT, "second answer ......"),
            said("m5", TurnMessage.Type.USER, "third question ....."));

    private final List<LlmPrompt> summaryRequests = new ArrayList<>();
    /** Whether the model fails what it is asked, as a provider that is down does. */
    private boolean failing;
    /** Whether the model's answer comes back cut off, as one does that a cancel of the turn broke off. */
    private boolean cutOff;
    /** The notes the plugin asked the store to keep, by message id. */
    private final Map<String, String> remembered = new HashMap<>();
    /** The session the store finds; none until a test puts one there. */
    private Session stored;
    private PluginRegistry registry;

    @BeforeEach
    void install_memory() {
        registry = new DefaultPluginRegistry();
        // A fresh store too: what a session kept, the summary among it, goes with the store.
        stored = null;
        registry.provide(TokenCounter.class, () -> String::length);
        // Fills {name} with what it is handed, so a test sees which variables a template was rendered with.
        registry.provide(PromptRenderer.class, () -> (template, variables) -> {
            String rendered = template;
            for (Map.Entry<String, Object> variable : variables.entrySet()) {
                rendered = rendered.replace("{" + variable.getKey() + "}", String.valueOf(variable.getValue()));
            }
            return rendered;
        });
        registry.provide(ModelGateway.class, () -> new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                summaryRequests.add(request);
                if (failing) {
                    throw new IllegalStateException("provider unavailable");
                }
                if (cutOff) {
                    return new LlmAnswer(List.of(TurnMessage.assistant("SUMM")), Usage.of(1, 1), true);
                }
                return LlmAnswer.of(List.of(TurnMessage.assistant("SUMMARY " + summaryRequests.size())), Usage.of(1, 1));
            }

            @Override
            public OptionalInt contextWindowTokens(ModelSettings settings) {
                return OptionalInt.of("large".equals(settings.model()) ? 1000 : 100);
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        });
        registry.provide(SessionStore.class, () -> new SessionStore() {
            @Override
            public TurnMessage updateMessageMetadata(SessionId sessionId, String messageId,
                                                     UnaryOperator<Map<String, Object>> change) {
                Map<String, Object> changed = change.apply(Map.of());
                remembered.put(messageId, (String) changed.get(SessionStore.COMPRESSED));
                return TurnMessage.assistant("").stored(messageId).withMetadata(changed);
            }

            @Override
            public Session create(Session session) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<Session> find(SessionId sessionId) {
                return Optional.ofNullable(stored);
            }

            @Override
            public Optional<Session> update(SessionId sessionId, UnaryOperator<Session> change) {
                // Where the summary is kept: with the session — the turn's own where no other is stored.
                stored = change.apply(stored == null ? SESSION : stored);
                return Optional.of(stored);
            }

            @Override
            public List<StoredMessage> history(SessionId sessionId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<StoredMessage> history(SessionId sessionId, TurnId turnId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int deleteRange(SessionId sessionId, long from, long to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void deleteMessages(SessionId sessionId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public SessionSteering findSteering(SessionId sessionId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public SessionSteering updateSteering(SessionId sessionId, UnaryOperator<SessionSteering> change) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<TurnMessage> messages(SessionId sessionId) {
                return history;
            }

            @Override
            public List<TurnMessage> messages(SessionId sessionId, TurnId turnId) {
                return messages(sessionId).stream().filter(message -> turnId.equals(message.turnId())).toList();
            }

            @Override
            public List<TurnMessage> append(SessionId sessionId, List<TurnMessage> messages) {
                throw new UnsupportedOperationException();
            }
        });
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("test")));
        registry.install(new MemoryPlugin());
        registry.start();
    }

    @Test
    void looking_at_the_working_memory_shows_what_would_be_sent_and_changes_nothing() {
        stored = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(),
                AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("any")
                        .maxRounds(5)
                        .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "compact", "maxConversationRatio", 0.9))
                        .build(),
                Map.of(), Instant.EPOCH);
        registry.after(SessionHook.INSTRUCTIONS, (context, instructions) -> instructions + " Be brief.");

        WorkingMemory memory = registry.get(MemoryInspection.class).inspect(SessionId.of("s1"));

        assertThat(memory.instructions()).isEqualTo("You help. Be brief.");
        assertThat(memory.contextWindowTokens()).hasValue(100);
        // The two turns before the one underway would be summarised first: they are not sent as said.
        assertThat(memory.messages()).extracting(entry -> entry.message().id(), WorkingMemory.Entry::sent)
                .containsExactly(tuple("m1", false), tuple("m2", false), tuple("m3", false), tuple("m4", false),
                        tuple("m5", true));
        assertThat(memory.totalTokens()).isEqualTo("You help. Be brief.".length() + "third question .....".length());
        // Nothing was summarised and nothing kept: looking again finds the same.
        assertThat(summaryRequests).isEmpty();
        assertThat(remembered).isEmpty();
        assertThat(memory.summary()).isEmpty();
    }

    @Test
    void the_working_memory_renders_the_instructions_with_the_facts_a_turn_renders_them_with() {
        stored = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(),
                AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("I am {agent_name} for {user_id} in {session_id}.")
                        .model("any")
                        .maxRounds(5)
                        .build(),
                Map.of(), Instant.EPOCH);

        WorkingMemory memory = registry.get(MemoryInspection.class).inspect(SessionId.of("s1"));

        assertThat(memory.instructions()).isEqualTo("I am helper for ada in s1.");
    }

    @Test
    void the_working_memory_measures_against_the_model_the_turn_runs_on() {
        stored = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(),
                AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("large")
                        .maxRounds(5)
                        .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "compact", "maxConversationRatio", 0.9))
                        .build(),
                Map.of(), Instant.EPOCH);

        WorkingMemory memory = registry.get(MemoryInspection.class).inspect(SessionId.of("s1"));

        assertThat(memory.contextWindowTokens()).hasValue(1000);
        // In a window ten times as large the whole history fits.
        assertThat(memory.messages()).allMatch(WorkingMemory.Entry::sent);
    }

    @Test
    void the_working_memory_shows_a_message_as_the_other_capabilities_hand_it_to_the_model() {
        stored = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(),
                AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("any")
                        .maxRounds(5)
                        .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "window", "maxConversationRatio", 10.0))
                        .build(),
                Map.of(), Instant.EPOCH);
        registry.contribute(MessageAsSent.class, (message, session) -> message.type() == TurnMessage.Type.USER
                ? said(message.id(), message.type(), "[note] " + message.text()) : message);

        WorkingMemory memory = registry.get(MemoryInspection.class).inspect(SessionId.of("s1"));

        assertThat(memory.messages().get(0).message().text()).isEqualTo("[note] first question ....");
        assertThat(memory.messages().get(0).sentAs()).as("added to, not shortened").isNull();
        assertThat(memory.messages().get(1).message().text()).isEqualTo("first answer .......");
    }

    @Test
    void what_a_call_asked_somebody_outside_is_neither_shown_as_working_memory_nor_summarised() {
        List<TurnMessage> withQuestion = new ArrayList<>(HISTORY);
        withQuestion.add(1, TurnMessage.interruption("c1", "bash", "tool_approval", Map.of("tool", "bash"))
                .inTurn(TurnId.of("turn-m1")).stored("q1"));
        history = withQuestion;
        stored = new Session(SESSION.id(), SESSION.userId(), Optional.empty(), AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .maxRounds(5)
                .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "compact"))
                .build(), Map.of(), Instant.EPOCH);

        WorkingMemory memory = registry.get(MemoryInspection.class).inspect(SESSION.id());
        int summarised = registry.get(MemoryCompaction.class).compact(SESSION.id());

        assertThat(memory.messages()).extracting(entry -> entry.message().id()).containsExactly("m1", "m2", "m3", "m4", "m5");
        assertThat(summarised).isEqualTo(4);
        assertThat(summaryRequests.get(0).history()).noneMatch(message -> message.type() == TurnMessage.Type.INTERRUPTION);
    }

    @Test
    void an_agent_that_asks_for_the_full_history_gets_it() {
        assertThat(texts(sent(Map.of("strategy", "full"), 0.5))).hasSize(5);
        assertThat(summaryRequests).isEmpty();
    }

    @Test
    void an_agent_without_memory_is_sent_only_the_turn_underway() {
        assertThat(texts(sent(Map.of("strategy", "none"), 1.0))).containsExactly("third question .....");
        assertThat(summaryRequests).isEmpty();
    }

    /** The second turn was steered: a message came into it while it ran, under its own turn id. */
    private static final List<TurnMessage> STEERED = List.of(
            said("m1", TurnMessage.Type.USER, "first question ...."),
            said("m2", TurnMessage.Type.ASSISTANT, "first answer ......."),
            said("turn-m3", "m3", TurnMessage.Type.USER, "the brief ........."),
            result("m4", "web_search", "found it"),
            said("turn-m3", "m5", TurnMessage.Type.USER, "and be quick ......"));

    @Test
    void a_message_steered_into_the_turn_underway_does_not_start_a_turn_of_its_own() {
        assertThat(texts(sent(Map.of("strategy", "none"), 1.0, STEERED)))
                .containsExactly("the brief .........", "found it", "and be quick ......");
        assertThat(texts(sent(Map.of("strategy", "window", "maxMessages", 3), 1.0, STEERED)))
                .as("the turn underway is sent whole").startsWith("the brief .........");
    }

    @Test
    void in_a_sub_agents_session_an_agent_without_memory_keeps_its_session() {
        Session subAgentSession = new Session(SessionId.of("s2"), UserId.of("ada"), Optional.of(SESSION.id()), null,
                Map.of(Session.SUB_AGENT_SESSION_NAME, "helper-1"), Instant.EPOCH);

        assertThat(texts(sent(subAgentSession, Map.of("strategy", "none"), 1.0, HISTORY))).hasSize(5);
        assertThat(texts(sent(subAgentSession, Map.of("strategy", "none"), 0.5, HISTORY)))
                .as("bounded by the context window as a window is").containsExactly("third question .....");
    }

    @Test
    void a_window_can_be_bounded_by_messages_counted_in_whole_turns() {
        // Three messages would cut the second turn in two; the window takes the turns that fit whole.
        assertThat(texts(sent(Map.of("strategy", "window", "maxMessages", 3), 1.0)))
                .containsExactly("second question ...", "second answer ......", "third question .....");
        assertThat(texts(sent(Map.of("strategy", "window", "maxMessages", 2), 1.0)))
                .containsExactly("third question .....");
    }

    @Test
    void a_window_leaves_out_the_oldest_turns_whole() {
        LlmPrompt sent = sent(Map.of("strategy", "window"), 0.7);

        assertThat(texts(sent)).containsExactly("second question ...", "second answer ......", "third question .....");
        assertThat(summaryRequests).isEmpty();
    }

    @Test
    void an_agent_that_says_nothing_compacts() {
        assertThat(MemoryConfig.of((Object) null).strategy()).isEqualTo(MemoryConfig.Strategy.COMPACT);

        LlmPrompt sent = sent(Map.of(), 0.9);

        assertThat(summaryRequests).hasSize(1);
        assertThat(sent.instructions()).endsWith("SUMMARY 1");
        assertThat(texts(sent)).containsExactly("third question .....");
    }

    @Test
    void a_summary_that_fails_leaves_out_what_does_not_fit_and_the_turn_goes_on() {
        failing = true;

        LlmPrompt sent = sent(Map.of(), 0.9);

        assertThat(summaryRequests).hasSize(1);
        assertThat(sent.instructions()).isEqualTo("You help.");
        assertThat(texts(sent)).as("as a window sends it").containsExactly("third question .....");
        assertThat(stored).as("no summary kept").isNull();

        failing = false;
        assertThat(sent(Map.of(), 0.9).instructions()).as("the next round summarises").endsWith("SUMMARY 2");
    }

    @Test
    void a_summary_that_came_back_cut_off_is_not_kept() {
        cutOff = true;

        LlmPrompt sent = sent(Map.of(), 0.9);

        assertThat(summaryRequests).hasSize(1);
        assertThat(sent.instructions()).as("no half a summary").isEqualTo("You help.");
        assertThat(texts(sent)).as("as a window sends it").containsExactly("third question .....");
        assertThat(stored).as("no summary kept").isNull();

        cutOff = false;
        assertThat(sent(Map.of(), 0.9).instructions()).as("the next round summarises").endsWith("SUMMARY 2");
    }

    @Test
    void a_model_call_on_the_side_is_never_fitted_nor_summarised() {
        AgentDefinition agent = AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .maxRounds(5)
                .metadata(MemoryPlugin.MEMORY, Map.of("maxConversationRatio", 0.1))
                .build();
        // A title, a review: each asks once with what it needs, over a history far beyond the agent's room.
        for (String purpose : List.of("title", "review", MemoryPlugin.NAME)) {
            List<LlmPrompt> sent = new ArrayList<>();
            registry.run(SessionHook.MODEL_CALL, new ModelCall(new AgentContext(SESSION, agent, TurnId.of("t3")),
                            new LlmPrompt(ModelSettings.NONE, "Name it.", List.of(), null, HISTORY), purpose, event -> { }),
                    call -> {
                        sent.add(call.prompt());
                        return LlmAnswer.of(List.of(), Usage.of(0, 0));
                    });
            assertThat(sent.get(0).history()).as(purpose).isEqualTo(HISTORY);
        }
        assertThat(summaryRequests).isEmpty();
    }

    @Test
    void at_most_a_budgets_worth_of_history_is_summarised_and_what_is_older_is_left_out() {
        // A budget of 30: the second turn alone is more, and it is the newest of what has to go.
        sent(Map.of("strategy", "compact"), 0.3);

        assertThat(summaryRequests).hasSize(1);
        assertThat(summaryRequests.get(0).history().get(0).text()).contains("second question", "second answer")
                .doesNotContain("first");
    }

    @Test
    void a_summary_is_made_by_the_model_the_assembly_names_for_such_tasks() {
        sent(Map.of("strategy", "compact"), 0.9);
        assertThat(summaryRequests.get(0).modelSettings()).as("without one: the agent's own").isEqualTo(ModelSettings.NONE);

        install_memory();
        registry.provide(BackgroundModel.class, () -> BackgroundModel.named("small"));
        summaryRequests.clear();
        sent(Map.of("strategy", "compact"), 0.9);
        assertThat(summaryRequests.get(0).modelSettings().model()).isEqualTo("small");
    }

    @Test
    void what_is_summarised_is_sized_by_the_window_of_the_model_that_writes_the_summary() {
        // The agent's model reads 1000, the summarising one 100: a budget's worth of the agent's
        // (80 of 1000) is more than the summariser's share (8 of 100), so only the newest turn that has to go is sent.
        registry.provide(BackgroundModel.class, () -> BackgroundModel.named("small"));
        AgentDefinition agent = AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help.")
                .model("large")
                .maxRounds(5)
                .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "compact", "maxConversationRatio", 0.08))
                .build();

        registry.run(SessionHook.MODEL_CALL, new ModelCall(new AgentContext(SESSION, agent, TurnId.of("t3")),
                        new LlmPrompt(ModelSettings.ofModel("large"), "You help.", List.of(), null, HISTORY), ModelCall.TURN,
                        event -> { }),
                call -> LlmAnswer.of(List.of(), Usage.of(0, 0)));

        assertThat(summaryRequests).hasSize(1);
        assertThat(summaryRequests.get(0).modelSettings().model()).isEqualTo("small");
        assertThat(summaryRequests.get(0).history().get(0).text()).contains("second question", "second answer")
                .doesNotContain("first");
    }

    @Test
    void compact_summarises_what_it_leaves_out_and_does_so_once() {
        LlmPrompt first = sent(Map.of("strategy", "compact"), 0.9);
        LlmPrompt second = sent(Map.of("strategy", "compact"), 0.9);

        assertThat(summaryRequests).hasSize(1);
        // Half the budget stays as said, and that is the turn underway; the two before it are summarised.
        assertThat(summaryRequests.get(0).history().get(0).text()).contains("first question", "second answer")
                .doesNotContain("third question");
        for (LlmPrompt sent : List.of(first, second)) {
            assertThat(sent.instructions()).startsWith("You help.").endsWith("SUMMARY 1");
            assertThat(texts(sent)).containsExactly("third question .....");
        }
    }

    @Test
    void the_summary_is_asked_through_the_model_call_hooks_and_what_a_hook_changes_is_what_the_model_reads() {
        List<String> purposes = new ArrayList<>();
        registry.around(SessionHook.MODEL_CALL, (call, next) -> {
            purposes.add(call.purpose());
            return next.apply(call.with(call.prompt().withLastUserMessage(message ->
                    message.withText(message.text().replace("first question", "[REDACTED]")))));
        });

        sent(Map.of("strategy", "compact"), 0.9);

        // The summary is asked while the turn's call is being prepared, so its hooks run first.
        assertThat(purposes).containsExactly("memory", ModelCall.TURN);
        assertThat(summaryRequests.get(0).history().get(0).text()).contains("[REDACTED]")
                .doesNotContain("first question");
        assertThat(summaryRequests.get(0).instructions()).as("memory leaves a summary call alone")
                .doesNotContain("SUMMARY");
    }

    @Test
    void asked_to_a_session_is_summarised_up_to_its_last_turn_and_only_what_no_summary_covers() {
        MemoryCompaction compaction = registry.get(MemoryCompaction.class);
        stored = new Session(SESSION.id(), SESSION.userId(), Optional.empty(), AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .maxRounds(5)
                .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "compact"))
                .build(), Map.of(), Instant.EPOCH);

        assertThat(compaction.compact(SESSION.id())).isEqualTo(4);
        assertThat(summaryRequests.get(0).history().get(0).text()).contains("first question", "second answer")
                .doesNotContain("third question");
        assertThat(compaction.compact(SESSION.id())).as("nothing new to cover").isZero();
        // The next model call starts from that summary and does not make another.
        assertThat(sent(Map.of("strategy", "compact"), 0.9).instructions()).endsWith("SUMMARY 1");
        assertThat(summaryRequests).hasSize(1);

        stored = new Session(SESSION.id(), SESSION.userId(), Optional.empty(), AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .maxRounds(5)
                .metadata(MemoryPlugin.MEMORY, Map.of("strategy", "window"))
                .build(),
                Map.of(), Instant.EPOCH);
        assertThat(compaction.compact(SESSION.id())).as("an agent that keeps no summary").isZero();
    }

    @Test
    void the_summary_can_be_placed_as_a_message_of_the_user() {
        LlmPrompt sent = sent(Map.of("strategy", "compact", "summaryPlacement", "user_message"), 0.9);

        assertThat(sent.instructions()).isEqualTo("You help.");
        assertThat(sent.history().get(0).type()).isEqualTo(TurnMessage.Type.USER);
        assertThat(sent.history().get(0).text()).endsWith("SUMMARY 1");
        assertThat(texts(sent).subList(1, 2)).containsExactly("third question .....");
        assertThat(sent.history()).hasSize(2);
    }

    @Test
    void an_old_tool_result_is_shown_as_a_note_and_stays_one_once_it_was() {
        List<TurnMessage> withResult = List.of(
                said("m1", TurnMessage.Type.USER, "list the files"),
                new TurnMessage("m2", TurnId.of("t"), TurnMessage.Type.TOOL_RESULT,
                        List.of(new ContentPart.Text("x".repeat(200))), List.of(), Map.of("callId", "c1")),
                said("m3", TurnMessage.Type.USER, "and now?"));

        LlmPrompt overBudget = sent(Map.of("strategy", "window", "keepRecentToolResults", 0), 0.9, withResult);

        assertThat(overBudget.history().get(1).text()).startsWith("[Tool result removed")
                .as("the note names the result, for whoever reads it again").contains("id=m2");
        assertThat(remembered).containsOnlyKeys("m2");

        // The store hands the message back with the note; shown is the note, however much room there is.
        List<TurnMessage> marked = List.of(withResult.get(0),
                new TurnMessage("m2", TurnId.of("t"), TurnMessage.Type.TOOL_RESULT, List.of(new ContentPart.Text("short")),
                        List.of(), Map.of(SessionStore.COMPRESSED, remembered.get("m2"))),
                withResult.get(2));
        assertThat(sent(Map.of("strategy", "window"), 1.0, marked).history().get(1).text())
                .isEqualTo(remembered.get("m2"));
    }

    /** Three turns: two old results and a skill's in the first, one result in the second, the third underway. */
    private static final List<TurnMessage> WITH_OLD_RESULTS = List.of(
            said("m1", TurnMessage.Type.USER, "read both files"),
            result("m2", "file_read", "a".repeat(15_000)),
            result("m3", "file_read", "b".repeat(15_000)),
            result("m4", "skill", "s".repeat(15_000)),
            said("m5", TurnMessage.Type.USER, "and the third"),
            result("m6", "file_read", "c".repeat(15_000)),
            said("m7", TurnMessage.Type.USER, "now compare them"));

    @Test
    void pruning_after_the_turn_notes_old_results_although_the_history_fits() {
        LlmPrompt sent = sent(Map.of("strategy", "window", "toolResultPruning", "after_turn",
                "keepRecentToolTokens", 1_000), 100_000, WITH_OLD_RESULTS);

        assertThat(sent.history().get(1).text()).startsWith("[Tool result removed").contains("id=m2");
        assertThat(sent.history().get(2).text()).startsWith("[Tool result removed").contains("id=m3");
        assertThat(sent.history().get(3).text()).as("a skill is instructions, not a result").startsWith("sss");
        assertThat(sent.history().get(5).text()).as("the turn before the one underway is left alone")
                .startsWith("ccc");
        assertThat(remembered).containsOnlyKeys("m2", "m3");
    }

    @Test
    void pruning_after_the_turn_counts_a_steered_message_in_the_turn_it_came_into() {
        List<TurnMessage> steered = List.of(
                said("m1", TurnMessage.Type.USER, "read both files"),
                result("m2", "file_read", "a".repeat(15_000)),
                said("m3", TurnMessage.Type.USER, "and the third"),
                result("m4", "file_read", "c".repeat(15_000)),
                said("turn-m3", "m5", TurnMessage.Type.USER, "also this"),
                result("m6", "file_read", "d".repeat(15_000)),
                said("turn-m3", "m7", TurnMessage.Type.USER, "now compare them"));

        LlmPrompt sent = sent(Map.of("strategy", "window", "toolResultPruning", "after_turn",
                "keepRecentToolTokens", 1_000), 100_000, steered);

        assertThat(texts(sent)).filteredOn(text -> text.startsWith("[Tool result removed")).isEmpty();
    }

    @Test
    void pruning_after_the_turn_keeps_the_newest_results_within_its_budget_and_what_is_not_worth_it() {
        LlmPrompt oneKept = sent(Map.of("strategy", "window", "toolResultPruning", "after_turn",
                "keepRecentToolTokens", 15_000), 100_000, WITH_OLD_RESULTS);

        // The newer of the two fits the budget; the older alone frees too little to change the history for.
        assertThat(texts(oneKept)).noneMatch(text -> text.startsWith("[Tool result removed"));
        assertThat(remembered).isEmpty();
    }

    @Test
    void pruning_when_full_and_off_leave_results_of_a_history_that_fits() {
        for (String pruning : List.of("when_full", "off")) {
            LlmPrompt sent = sent(Map.of("strategy", "window", "toolResultPruning", pruning),
                    100_000, WITH_OLD_RESULTS);
            assertThat(sent.history()).as(pruning).isEqualTo(WITH_OLD_RESULTS);
        }
    }

    @Test
    void pruning_off_notes_nothing_also_when_the_history_does_not_fit() {
        LlmPrompt sent = sent(Map.of("strategy", "window", "toolResultPruning", "off"), 500, WITH_OLD_RESULTS);

        assertThat(texts(sent)).noneMatch(text -> text.startsWith("[Tool result removed"));
        assertThat(remembered).isEmpty();
    }

    @Test
    void a_setting_nothing_reads_is_refused_when_it_is_saved() {
        assertThatThrownBy(() -> MemoryPlugin.check(Map.of("kind", "auto_compact")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'kind' is no memory setting");
        assertThatThrownBy(() -> MemoryPlugin.check(Map.of("toolResultPruning", "sometimes")))
                .isInstanceOf(IllegalArgumentException.class);
        MemoryPlugin.check(Map.of("strategy", "compact", "toolResultPruning", "after_turn"));
    }

    @Test
    void a_history_that_fits_is_sent_as_it_is() {
        assertThat(sent(Map.of("strategy", "compact"), 1.0).history()).isEqualTo(HISTORY);
        assertThat(summaryRequests).isEmpty();
    }

    /** What the model is sent when an agent with these memory settings asks with the history. */
    private LlmPrompt sent(Map<String, Object> memory, double ratio) {
        return sent(memory, ratio, HISTORY);
    }

    private LlmPrompt sent(Map<String, Object> memory, double ratio, List<TurnMessage> history) {
        return sent(SESSION, memory, ratio, history);
    }

    private LlmPrompt sent(Session session, Map<String, Object> memory, double ratio, List<TurnMessage> history) {
        Map<String, Object> settings = new HashMap<>(memory);
        settings.put("maxConversationRatio", ratio);
        AgentDefinition agent = AgentDefinition.builder()
                .name("helper")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .maxRounds(5)
                .metadata(MemoryPlugin.MEMORY, settings)
                .build();
        List<LlmPrompt> sent = new ArrayList<>();
        registry.run(SessionHook.MODEL_CALL,
                new ModelCall(new AgentContext(session, agent, TurnId.of("t3")),
                        new LlmPrompt(ModelSettings.NONE, "You help.", List.of(), null, history), ModelCall.TURN, event -> { }),
                call -> {
                    sent.add(call.prompt());
                    return LlmAnswer.of(List.of(), Usage.of(0, 0));
                });
        return sent.get(0);
    }

    private static List<String> texts(LlmPrompt request) {
        return request.history().stream().map(TurnMessage::text).toList();
    }

    private static TurnMessage result(String id, String toolName, String text) {
        return new TurnMessage(id, TurnId.of("t"), TurnMessage.Type.TOOL_RESULT, List.of(new ContentPart.Text(text)), List.of(),
                Map.of("callId", "c-" + id, "toolName", toolName));
    }

    /** A user's message opens a turn of its own; what else is said belongs to the turn before it. */
    private static TurnMessage said(String id, TurnMessage.Type type, String text) {
        return said(type == TurnMessage.Type.USER ? "turn-" + id : "t", id, type, text);
    }

    private static TurnMessage said(String turnId, String id, TurnMessage.Type type, String text) {
        return new TurnMessage(id, TurnId.of(turnId), type, List.of(new ContentPart.Text(text)), List.of(), Map.of());
    }
}
