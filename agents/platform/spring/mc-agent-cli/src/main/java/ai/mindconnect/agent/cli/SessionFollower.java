package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.cli.agentclient.AgentClient;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.Remember;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.view.TurnEventView;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.session.domain.TurnRequest;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Follows a session's turns on the console: shows a turn while it runs, with the input line under
 * it, and asks at the prompt what the session tree waits for. The REPL around it reads commands and
 * messages; what happens once a message is sent happens here.
 */
final class SessionFollower {

    /** How long the messages said into an ended turn may take to stand in line as a turn of their own. */
    private static final Duration HAND_ON_PATIENCE = Duration.ofSeconds(5);

    private final CliConsole console;
    private final ManagedSession session;
    private final AgentClient client;

    SessionFollower(CliConsole console, ManagedSession session, AgentClient client) {
        this.console = console;
        this.session = session;
        this.client = client;
    }

    /**
     * Sends the message, with the images whose files it names, and shows the turn it starts until it
     * stands still; {@link #follow} goes on from there.
     */
    void submit(String userMessage) {
        TurnRequest request = new MessagePartReader(session.directories().workingDirectory()
                .orElse(Path.of("").toAbsolutePath())).request(session.id(), userMessage);
        request.input().stream().filter(ContentPart.Image.class::isInstance).map(ContentPart.Image.class::cast)
                .forEach(image -> System.out.println("\033[90m  📎 image: " + image.name() + "\033[0m"));
        followTurn((started, shown) -> client.submit(request, started, shown), List.of());
    }

    /**
     * Stays with the session until it rests or asks something the user leaves open: answers what is
     * asked, and shows each turn that comes next — a follow-up said elsewhere, or the turn the
     * messages said into an ended turn are handed on as — as the turn the user started is shown.
     */
    void follow() {
        while (answerOpenInterruptions()) {
            Optional<Turn> next = client.nextTurn(session.id(), HAND_ON_PATIENCE);
            if (next.isEmpty() || next.get().waitsForAnswer() && client.openInterruptions(session.id()).isEmpty()) {
                return;
            }
            if (!next.get().waitsForAnswer()) {
                TurnId turnId = next.get().id();
                followTurn((started, shown) -> client.follow(turnId, started, shown), List.of());
            }
        }
    }

    /**
     * Asks at the prompt what waits for an answer in the session and the sessions beneath it, gives
     * the answers together and shows the turn that goes on with them — until nothing waits any more,
     * or the user leaves what is left open with a bare enter.
     *
     * @return whether nothing is left open
     */
    private boolean answerOpenInterruptions() {
        List<Interruption> open = client.openInterruptions(session.id());
        while (!open.isEmpty()) {
            List<InterruptionAnswer> answers = new ArrayList<>();
            List<Map.Entry<SessionId, String>> insteads = new ArrayList<>();
            for (Interruption asked : open) {
                askAtThePrompt(asked, insteads).ifPresent(answers::add);
            }
            if (answers.isEmpty()) {
                System.out.println("\033[90m[Left open — press enter at the prompt to be asked again.]\033[0m");
                return false;
            }
            // Said before the answers: the turn that waits takes it up once it goes on, after the denial.
            insteads.forEach(instead -> client.say(instead.getKey(), instead.getValue()));
            List<NotDelivered> refused = new ArrayList<>();
            followTurn((started, shown) ->
                    refused.addAll(client.submitResume(session.id(), answers, started, shown).notDelivered()),
                    callsAnswered(open, answers));
            for (NotDelivered each : refused) {
                System.out.println("[Answer to " + each.answer().interruptionId() + switch (each.reason()) {
                    case NOT_WAITING -> " no longer awaited — answered elsewhere or timed out.]";
                    case WRONG_KIND -> " not taken — the question asks for another kind of answer.]";
                });
            }
            open = client.openInterruptions(session.id());
        }
        return true;
    }

    /** The session's own calls whose approval was answered: they go on now, and their end names only the tool. */
    private List<TurnEventView.ToolCallStarted> callsAnswered(List<Interruption> open, List<InterruptionAnswer> answers) {
        Set<String> answered = answers.stream().map(InterruptionAnswer::interruptionId).collect(Collectors.toSet());
        return open.stream()
                .filter(asked -> answered.contains(asked.id()) && asked.sessionId().equals(session.id()))
                .flatMap(asked -> asked.toolApproval().stream().map(call ->
                        new TurnEventView.ToolCallStarted(asked.id(), call.toolName(), asked.runsWith())))
                .toList();
    }

    /**
     * One thing the session tree waits for, asked at the prompt: an approval takes {@code y}, {@code a}
     * or {@code n}, or a sentence, which denies and is said to the agent that asked, as harnesses take
     * "do this instead"; a question takes a line of text. Empty when the user leaves it open with a
     * bare enter.
     */
    private Optional<InterruptionAnswer> askAtThePrompt(Interruption asked, List<Map.Entry<SessionId, String>> insteads) {
        String where = asked.sessionId().equals(session.id()) ? ""
                : "  \033[90m(sub-agent session " + asked.sessionId().value().substring(0, 8) + "…)\033[0m";
        Optional<ToolCall> approval = asked.toolApproval();
        if (approval.isPresent()) {
            Optional<String> change = new FileChangeRenderer(session.directories().workingDirectory()
                    .orElse(Path.of("").toAbsolutePath())).render(approval.get().toolName(), asked.runsWith());
            System.out.println("\n\033[33m⚠ approval required: tool '" + approval.get().toolName() + "'"
                    + (change.isPresent() ? "" : " " + asked.runsWith()) + "\033[0m" + where);
            change.ifPresent(System.out::println);
            String line = console.nextLine("  allow? [y] once, [a] for this session, [n] deny,"
                    + " or type what to do instead, then enter: ").trim();
            if (line.isEmpty()) {
                return Optional.empty();
            }
            String key = line.toLowerCase(Locale.ROOT);
            if (!Set.of("y", "yes", "a", "n", "no").contains(key)) {
                insteads.add(Map.entry(asked.sessionId(), line));
                System.out.println("\033[90m  ↪ denied; said to the agent: " + line + "\033[0m");
            }
            return Optional.of(InterruptionAnswer.approval(asked.id(), key.startsWith("y") || key.equals("a"),
                    key.equals("a") ? Optional.of(Remember.SESSION) : Optional.empty()));
        }
        System.out.println("\n\033[33m? " + asked.question().orElse(asked.kind() + " " + asked.details())
                + "\033[0m" + where);
        String reply = console.nextLine("  your answer, then enter: ").trim();
        return reply.isEmpty() ? Optional.empty() : Optional.of(InterruptionAnswer.text(asked.id(), reply));
    }

    /**
     * Shows the turn {@code starting} sets going until it stands still — it has ended, or it waits for
     * an answer. In a terminal the input line stays under it meanwhile: Esc cancels the turn, and a
     * line entered there is said into it.
     *
     * @param callsGoingOn those that began before this part of the turn and end in it
     */
    private void followTurn(BiConsumer<Consumer<TurnId>, Consumer<TurnEventView>> starting,
                            List<TurnEventView.ToolCallStarted> callsGoingOn) {
        System.out.println("\nAgent:" + (console.interactive()
                ? " \033[90m(Esc cancels; type and press enter to say something into the turn)\033[0m" : ""));
        TurnRenderer renderer = new TurnRenderer(console);
        callsGoingOn.forEach(renderer::show);
        AtomicReference<TurnId> following = new AtomicReference<>();
        AtomicBoolean cancelSent = new AtomicBoolean(false);
        FutureTask<Void> turn = new FutureTask<>(() -> {
            // After a cancel the model may still write until the loop sees it: that is not shown.
            starting.accept(following::set, view -> {
                if (!cancelSent.get()) {
                    renderer.show(view);
                }
            });
            return null;
        });
        Thread.ofVirtual().name("cli-turn").start(turn);
        console.whileRunning(turn, () -> cancel(following.get(), cancelSent), this::say);
        try {
            turn.get();
        } catch (ExecutionException e) {
            if (!(e.getCause() instanceof CancellationException)) {
                System.out.println("[Error: " + e.getCause().getMessage() + "]");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        renderer.finish();
        System.out.println();
        if (cancelSent.get()) {
            System.out.println("\033[90m(cancelled)\033[0m");
        }
        Optional.ofNullable(following.get()).flatMap(client::findTurn).flatMap(TurnEndNotice::of)
                .ifPresent(notice -> System.out.println("\033[33m[" + notice + "]\033[0m"));
        if (renderer.toolCalls() > 0) {
            System.out.println("\033[90m(" + renderer.toolCalls() + " tool call"
                    + (renderer.toolCalls() > 1 ? "s" : "") + " executed — use /tool-calls for details)\033[0m");
        }
    }

    /** Cancels the followed turn once; nothing before it has started. */
    private void cancel(TurnId turnId, AtomicBoolean cancelSent) {
        if (turnId != null && cancelSent.compareAndSet(false, true)) {
            client.cancel(turnId);
        }
    }

    /** Says {@code text} into the session: into the running turn, or else as its next turn. */
    private void say(String text) {
        boolean taken = client.say(session.id(), text);
        console.println("\033[90m  " + (taken ? "↪ taken up after the current step: " + text
                : "↪ sent as the next message: " + text) + "\033[0m");
    }
}
