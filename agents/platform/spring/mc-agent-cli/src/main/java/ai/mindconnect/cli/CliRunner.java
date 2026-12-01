package ai.mindconnect.cli;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.cli.agentclient.AgentClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

@Component
public class CliRunner implements CommandLineRunner {

    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final AgentClient client;
    private final InitialDataLoader initialDataLoader;
    private final CliStateStore stateStore;
    private final String userId;
    /** The runtime's mapper, which indents as {@link CliConfig} says. */
    private final ObjectMapper prettyMapper;
    /** Where the runtime keeps its data, for the notice about an earlier CLI's. */
    private final Path dataDirectory;

    public CliRunner(AgentClient client,
                     InitialDataLoader initialDataLoader,
                     CliStateStore stateStore,
                     @Value("${mindconnect.user.id:${user.name}}") String userId,
                     ObjectMapper prettyMapper,
                     @Value("${mindconnect.data.base-dir:data}") String dataDirectory) {
        this.client = client;
        this.initialDataLoader = initialDataLoader;
        this.stateStore = stateStore;
        this.userId = userId;
        this.prettyMapper = prettyMapper;
        this.dataDirectory = Path.of(dataDirectory);
    }

    @Override
    public void run(String... args) {
        Scanner scanner = new Scanner(System.in);
        // The typed user id for this run; the field keeps the configured string.
        UserId userId = UserId.of(this.userId);

        printBanner();
        OldDataNotice.of(Path.of(""), dataDirectory).ifPresent(System.out::println);

        initialDataLoader.load((type, name, diff) -> {
            System.out.println("\n\033[33m⚠ Initial data update: " + type + " '" + name + "' differs from stored version:\033[0m");
            System.out.print(diff);
            System.out.print("Overwrite stored version? [y/N] ");
            String answer = scanner.nextLine().trim();
            return answer.equalsIgnoreCase("y");
        });

        // Resume "where the user was" from the persisted CLI state. Falls back gracefully
        // if the stored agent or session no longer exists (e.g. deleted between runs).
        Resume resume = resolveResume(stateStore.load(), userId, client);

        while (true) {
            ManagedAgent selectedAgent = resume.agent != null
                    ? resume.agent
                    : selectAgent(scanner, client);
            if (selectedAgent == null) break;

            ManagedSession session;
            if (resume.session != null) {
                session = resume.session;
                System.out.println("[Resumed session " + sessionLabel(session) + "]");
            } else {
                stateStore.save(CliState.sessionList(selectedAgent.id().value()));
                session = pickOrStartSession(scanner, selectedAgent, userId, client);
                if (session == null) {
                    resume = Resume.none();
                    stateStore.save(CliState.agentList());
                    continue;
                }
            }
            // Resume hint consumed — subsequent loop iterations behave normally.
            resume = Resume.none();
            stateStore.save(CliState.activeSession(selectedAgent.id().value(), session.id().value()));

            printSessionHeader(selectedAgent, session);
            printHistory(session, client);
            answerOpenInterruptions(scanner, session, client);

            while (true) {
                System.out.print("\nYou: ");
                String input = scanner.nextLine().trim();

                if (input.equals("/quit") || input.equals("/exit")) {
                    System.out.println("Goodbye!");
                    return;
                }

                if (input.equals("/back")) {
                    System.out.println("[Returned to agent selection.]");
                    stateStore.save(CliState.agentList());
                    break;
                }

                if (input.equals("/new")) {
                    session = client.startSession(selectedAgent.id(), userId, launchDir());
                    stateStore.save(CliState.activeSession(selectedAgent.id().value(), session.id().value()));
                    printSessionHeader(selectedAgent, session);
                    printHistory(session, client);
                    continue;
                }

                if (input.equals("/sessions")) {
                    ManagedSession picked = pickSession(scanner, selectedAgent, userId, client);
                    if (picked != null) {
                        session = picked;
                        stateStore.save(CliState.activeSession(selectedAgent.id().value(), session.id().value()));
                        printSessionHeader(selectedAgent, session);
                        printHistory(session, client);
                        answerOpenInterruptions(scanner, session, client);
                    }
                    continue;
                }

                if (input.equals("/help")) {
                    printHelp();
                    continue;
                }

                if (input.equals("/tools")) {
                    printTools(selectedAgent, client);
                    continue;
                }

                if (input.equals("/tool-calls") || input.startsWith("/tool-calls ")) {
                    String arg = input.length() > "/tool-calls".length()
                            ? input.substring("/tool-calls".length()).trim() : "";
                    printToolCallHistory(session, client, arg);
                    continue;
                }

                if (input.equals("/messages") || input.startsWith("/messages ")) {
                    String arg = input.length() > "/messages".length()
                            ? input.substring("/messages".length()).trim() : "";
                    printMessageList(session, client, arg);
                    continue;
                }

                if (input.equals("/history") || input.startsWith("/history ")) {
                    String arg = input.length() > "/history".length()
                            ? input.substring("/history".length()).trim() : "";
                    printHistoryWithArg(session, client, arg);
                    continue;
                }

                if (input.equals("/memory")) {
                    printMemory(session, selectedAgent, client);
                    continue;
                }

                if (input.equals("/compress")) {
                    compressMemory(session, client);
                    continue;
                }

                if (input.equals("/add-dir") || input.startsWith("/add-dir ")) {
                    String dir = input.length() > 8 ? input.substring(8).trim() : "";
                    if (dir.isEmpty()) {
                        System.out.println("[Usage: /add-dir <dir> — lets the tools reach that directory by absolute path]");
                        continue;
                    }
                    try {
                        java.util.List<String> dirs = new java.util.ArrayList<>(
                                session.directories().additional().stream().map(String::valueOf).toList());
                        dirs.add(client.directory(session, dir));
                        session = client.changeWorkingDir(session.id(),
                                session.directories().working().map(String::valueOf).orElse(null), dirs);
                        printDirectories(session);
                    } catch (Exception e) {
                        System.out.println("[/add-dir failed: " + rootMessage(e) + "]");
                    }
                    continue;
                }

                if (input.equals("/dirs")) {
                    printDirectories(session);
                    continue;
                }

                if (input.equals("/cd") || input.startsWith("/cd ")) {
                    String dir = input.length() > 3 ? input.substring(3).trim() : "";
                    try {
                        session = client.changeWorkingDir(session.id(),
                                dir.isEmpty() ? null : client.directory(session, dir));
                        System.out.println(session.directories().working().isPresent()
                                ? "[Working directory: " + session.directories().working().get() + "]"
                                : "[Working directory cleared — the tools use the runtime's default.]");
                    } catch (Exception e) {
                        System.out.println("[/cd failed: " + rootMessage(e) + "]");
                    }
                    continue;
                }

                if (input.startsWith("/message ")) {
                    String arg = input.substring("/message ".length()).trim();
                    try {
                        int seq = Integer.parseInt(arg);
                        printMessage(session, seq, client);
                    } catch (NumberFormatException e) {
                        System.out.println("[Usage: /message <sequenceNum>]");
                    }
                    continue;
                }

                if (input.startsWith("/delete-message ")) {
                    String arg = input.substring("/delete-message ".length()).trim();
                    int[] range = parseDeleteMessageRange(arg, session, client);
                    if (range == null) {
                        System.out.println("[Usage: /delete-message <seq>" +
                                "  |  /delete-message <from>-<to>" +
                                "  |  /delete-message <from>-last" +
                                "  |  /delete-message last-<n>]");
                        continue;
                    }
                    int fromSeq = range[0];
                    int toSeq = range[1];
                    // Tolerate reversed ranges ("10-1" = same as "1-10").
                    if (toSeq < fromSeq) {
                        int swap = fromSeq; fromSeq = toSeq; toSeq = swap;
                    }
                    int deleted = client.deleteMessages(session.id(), fromSeq, toSeq);
                    if (deleted == 0) {
                        System.out.println("[No messages found in range " + fromSeq + "-" + toSeq + ".]");
                    } else {
                        System.out.println("✓ Deleted " + deleted + " message(s) (seq " + fromSeq + "-" + toSeq + ").");
                    }
                    continue;
                }

                // A bare enter shows what a sub-agent in the background has asked meanwhile.
                if (input.isEmpty()) {
                    answerOpenInterruptions(scanner, session, client);
                    continue;
                }

                streamAgentResponse(scanner, session, input, client);
            }
        }
    }

    private ManagedSession pickOrStartSession(Scanner scanner, ManagedAgent agent,
                                             UserId userId, AgentClient client) {
        List<ManagedSession> sessions = client.listSessions(agent.id(), userId);
        if (sessions.isEmpty()) {
            return client.startSession(agent.id(), userId, launchDir());
        }

        while (true) {
            List<ManagedSession> current = client.listSessions(agent.id(), userId);
            System.out.println("\nSessions for " + agent.definition().name() + ":");
            System.out.println("  0) [New session]");
            for (int i = 0; i < current.size(); i++) {
                System.out.println("  " + (i + 1) + ") " + sessionLabel(current.get(i)));
            }
            System.out.print("Select session (number), /delete <n>, or /back: ");
            String input = scanner.nextLine().trim();

            if (input.equals("/back") || input.equals("/quit")) return null;

            if (input.startsWith("/delete ")) {
                try {
                    int idx = Integer.parseInt(input.substring("/delete ".length()).trim());
                    if (idx >= 1 && idx <= current.size()) {
                        ManagedSession toDelete = current.get(idx - 1);
                        client.deleteSession(toDelete.id());
                        System.out.println("✓ Session " + idx + " deleted.");
                    } else {
                        System.out.println("[Invalid session number.]");
                    }
                } catch (NumberFormatException e) {
                    System.out.println("[Usage: /delete <n>]");
                }
                continue;  // re-display updated list
            }

            try {
                int idx = Integer.parseInt(input);
                if (idx == 0) return client.startSession(agent.id(), userId, launchDir());
                if (idx >= 1 && idx <= current.size()) {
                    return current.get(idx - 1);
                }
            } catch (NumberFormatException ignored) {}

            System.out.println("[Invalid selection, starting new session.]");
            return client.startSession(agent.id(), userId, launchDir());
        }
    }

    private ManagedSession pickSession(Scanner scanner, ManagedAgent agent,
                                      UserId userId, AgentClient client) {
        List<ManagedSession> sessions = client.listSessions(agent.id(), userId);
        if (sessions.isEmpty()) {
            System.out.println("[No sessions found.]");
            return null;
        }

        System.out.println("\nSessions for " + agent.definition().name() + ":");
        for (int i = 0; i < sessions.size(); i++) {
            System.out.println("  " + (i + 1) + ") " + sessionLabel(sessions.get(i)));
        }
        System.out.print("Select session (number) or enter to cancel: ");
        String input = scanner.nextLine().trim();
        if (input.isEmpty()) return null;

        try {
            int idx = Integer.parseInt(input) - 1;
            if (idx >= 0 && idx < sessions.size()) {
                return sessions.get(idx);
            }
        } catch (NumberFormatException ignored) {}

        System.out.println("[Invalid selection.]");
        return null;
    }

    private String sessionLabel(ManagedSession session) {
        String date = DATE_FMT.format(session.createdAt());
        String title = session.title().orElse("(untitled)");
        return title + "  [" + date + "]  " + session.id().value().substring(0, 8) + "…";
    }

    /** Where a new session works: the directory the CLI was launched in. */
    private static String launchDir() {
        return System.getProperty("user.dir");
    }

    private static String rootMessage(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        return cause.getMessage() == null ? cause.toString() : cause.getMessage();
    }

    /** The session's directories, as the header and {@code /dirs} show them. */
    private static void printDirectories(ManagedSession session) {
        if (session.directories().working().isPresent()) {
            System.out.println("[Working directory: " + session.directories().working().get() + " — change with /cd <dir>]");
        } else if (!session.directories().additional().isEmpty()) {
            System.out.println("[No working directory — the tools use the runtime's default; set one with /cd <dir>]");
        }
        if (!session.directories().additional().isEmpty()) {
            System.out.println("[Also reachable by absolute path: " + String.join(", ", session.directories().additional().stream().map(String::valueOf).toList())
                    + " — extend with /add-dir <dir>]");
        }
    }

    private void printSessionHeader(ManagedAgent agent, ManagedSession session) {
        System.out.println("\n[Session: " + sessionLabel(session) + "]");
        printDirectories(session);
        System.out.println("Type /back, /sessions, /tools, /tool-calls, /messages, /history, /memory, /compress, /quit or /help.");
    }

    private void printHistory(ManagedSession session, AgentClient client) {
        renderHistory(session, client, client.loadHistory(session.id()), null);
    }

    /**
     * Slash-command variant. Accepts:
     * <ul>
     *   <li>empty / no arg → whole conversation (same as the auto-print on session open)</li>
     *   <li>{@code "all"}  → same as default</li>
     *   <li>integer N      → only the last N CHAT pairs (each pair = user + agent)</li>
     * </ul>
     */
    private void printHistoryWithArg(ManagedSession session, AgentClient client, String arg) {
        List<ManagedMessage> all;
        try { all = client.loadHistory(session.id()); }
        catch (Exception e) {
            System.out.println("[Failed to load history: " + e.getMessage() + "]");
            return;
        }
        Integer pairLimit = null;
        if (arg != null && !arg.isEmpty() && !arg.equalsIgnoreCase("all")) {
            try {
                int n = Integer.parseInt(arg);
                if (n <= 0) {
                    System.out.println("[Argument must be a positive integer]");
                    return;
                }
                pairLimit = n;
            } catch (NumberFormatException e) {
                System.out.println("[Usage: /history  |  /history all  |  /history <n>]");
                return;
            }
        }
        renderHistory(session, client, all, pairLimit);
    }

    /**
     * Renders the CHAT-only view of a conversation. Tool-call clusters between an
     * agent CHAT and the next message are summarised as a one-line hint.
     * <p>
     * If {@code pairLimit} is non-null, only the last {@code pairLimit} CHAT pairs
     * (user + agent) are shown. The full message list is still passed in so that
     * tool-call counts attached to a kept agent message are computed correctly.
     */
    private void renderHistory(ManagedSession session, AgentClient client,
                                List<ManagedMessage> history, Integer pairLimit) {
        if (history.isEmpty()) {
            String welcome = session.agentId().flatMap(client::findAgent)
                    .flatMap(ManagedAgent::welcomeMessage).orElse(null);
            if (welcome != null && !welcome.isBlank()) {
                System.out.println("\nAgent:\n" + welcome);
            } else {
                System.out.println("\n[No messages in this session yet.]");
            }
            return;
        }

        // If a pair limit is set, find the sequence number from which onwards we render.
        long minSeqToShow = Long.MIN_VALUE;
        if (pairLimit != null) {
            // Walk backwards over CHAT messages, count user→agent pairs.
            int pairsCounted = 0;
            for (int k = history.size() - 1; k >= 0; k--) {
                ManagedMessage m = history.get(k);
                if (isFromUser(m)) {
                    pairsCounted++;
                    if (pairsCounted >= pairLimit) {
                        minSeqToShow = m.sequence();
                        break;
                    }
                }
            }
            if (pairsCounted == 0) {
                System.out.println("\n[No CHAT messages to show.]");
                return;
            }
        }

        String headerSuffix = pairLimit != null
                ? " (last " + pairLimit + " pair" + (pairLimit > 1 ? "s" : "") + ")"
                : "";
        System.out.println("\n── History" + headerSuffix + " ─────────────────────────────");
        int i = 0;
        while (i < history.size()) {
            ManagedMessage m = history.get(i);
            if (isChat(m) && m.sequence() >= minSeqToShow) {
                String speaker = isFromUser(m) ? "You" : "Agent";
                // Count any tool calls that follow this agent message before the next one said
                int toolCallCount = 0;
                if (!isFromUser(m)) {
                    int j = i + 1;
                    while (j < history.size() && !isChat(history.get(j))) {
                        if (history.get(j).message().type() == TurnMessage.Type.TOOL_CALL) {
                            toolCallCount++;
                        }
                        j++;
                    }
                }
                System.out.print("\n" + speaker + ":\n" + m.message().text());
                if (toolCallCount > 0) {
                    System.out.print("\n\033[90m(" + toolCallCount
                            + " tool call" + (toolCallCount > 1 ? "s" : "") + " executed — use /tool-calls for details)\033[0m");
                }
                System.out.println();
            }
            // Skip TOOL_CALL and TOOL_RESULT — shown as hint above
            i++;
        }
        System.out.println("── End of history ───────────────────────");
    }

    private ManagedAgent selectAgent(Scanner scanner, AgentClient client) {
        List<ManagedAgent> agents = client.listAgents();
        System.out.println("\nAvailable agents:");
        for (int i = 0; i < agents.size(); i++) {
            System.out.println("  " + (i + 1) + ") " + agents.get(i).definition().name()
                    + " — " + agents.get(i).definition().description());
        }
        System.out.print("\nSelect agent (number) or /quit: ");
        String input = scanner.nextLine().trim();

        if (input.equals("/quit") || input.equals("/exit")) {
            System.out.println("Goodbye!");
            return null;
        }

        try {
            int idx = Integer.parseInt(input) - 1;
            if (idx >= 0 && idx < agents.size()) return agents.get(idx);
        } catch (NumberFormatException ignored) {}

        System.out.println("[Invalid selection, please try again.]");
        return selectAgent(scanner, client);
    }

    /** Sends the message and shows the turn, then asks at the prompt what it or a session beneath it waits for. */
    private void streamAgentResponse(Scanner scanner, ManagedSession session, String userMessage, AgentClient client) {
        followTurn(session, () -> Optional.of(client.submit(session.id(), userMessage)), client);
        answerOpenInterruptions(scanner, session, client);
        printContextBar(session, client);
    }

    /**
     * Asks at the prompt what waits for an answer in the session and the sessions beneath it, gives
     * the answers together and shows the turn that goes on with them — until nothing waits any more,
     * or the user leaves what is left open with a bare enter.
     */
    private void answerOpenInterruptions(Scanner scanner, ManagedSession session, AgentClient client) {
        List<Interruption> open = client.openInterruptions(session.id());
        while (!open.isEmpty()) {
            List<InterruptionAnswer> answers = new ArrayList<>();
            for (Interruption asked : open) {
                askAtThePrompt(scanner, session, asked).ifPresent(answers::add);
            }
            if (answers.isEmpty()) {
                System.out.println("\033[90m[Left open — press enter at the prompt to be asked again.]\033[0m");
                return;
            }
            List<InterruptionAnswer> late = new ArrayList<>();
            followTurn(session, () -> {
                AnswerDelivery delivery = client.answer(session.id(), answers);
                late.addAll(delivery.notDelivered());
                return delivery.turns().stream().findFirst();
            }, client);
            if (!late.isEmpty()) {
                System.out.println("[" + late.size() + " answer(s) no longer awaited — answered elsewhere or timed out.]");
            }
            open = client.openInterruptions(session.id());
        }
    }

    /**
     * One thing the session tree waits for, asked at the prompt: an approval takes {@code y}, {@code a}
     * or {@code n}, a question a line of text. Empty when the user leaves it open with a bare enter.
     */
    private Optional<InterruptionAnswer> askAtThePrompt(Scanner scanner, ManagedSession session, Interruption asked) {
        String where = asked.sessionId().equals(session.id().value()) ? ""
                : "  \033[90m(sub-agent session " + asked.sessionId().substring(0, 8) + "…)\033[0m";
        Optional<ToolCall> approval = asked.toolApproval();
        if (approval.isPresent()) {
            System.out.println("\n\033[33m⚠ approval required: tool '" + approval.get().toolName() + "' "
                    + approval.get().arguments() + "\033[0m" + where);
            System.out.print("  allow? [y] once, [a] for this session, [n] deny, then enter: ");
            String line = scanner.nextLine().trim().toLowerCase(Locale.ROOT);
            char key = line.isEmpty() ? ' ' : line.charAt(0);
            return key == 'y' || key == 'a' || key == 'n'
                    ? Optional.of(InterruptionAnswer.approval(asked.id(), key != 'n', key == 'a'))
                    : Optional.empty();
        }
        System.out.println("\n\033[33m? " + asked.question().orElse(asked.kind() + " " + asked.details())
                + "\033[0m" + where);
        System.out.print("  your answer, then enter: ");
        String reply = scanner.nextLine().trim();
        return reply.isEmpty() ? Optional.empty() : Optional.of(InterruptionAnswer.text(asked.id(), reply));
    }

    /**
     * Shows the turn {@code starting} sets going until it stands still — it has ended, or it waits for
     * an answer — while {@code q} + enter cancels it.
     */
    private void followTurn(ManagedSession session, Supplier<Optional<TurnId>> starting, AgentClient client) {
        System.out.println("\nAgent: \033[90m(press q + enter to cancel)\033[0m");
        boolean[] inStatus = {false};       // true while a status line is being shown
        boolean[] textActive = {false};     // true while we are currently printing tokens on a line
        int[] toolCallCount = {0};
        // Tracks how many lines of plain agent text we have already emitted, so we
        // can erase them again if a reviewer revises the answer afterwards.
        int[] streamedLines = {0};
        StringBuilder[] streamed = {new StringBuilder()};
        // Polled cancel watcher: while the stream runs, watch stdin for 'q\n'.
        // Lives only for the duration of this turn; stops itself when streamDone is set.
        AtomicBoolean streamDone = new AtomicBoolean(false);
        AtomicBoolean cancelSent = new AtomicBoolean(false);
        AtomicReference<TurnId> following = new AtomicReference<>();
        Thread cancelWatcher = startCancelWatcher(client, following, streamDone, cancelSent);
        try {
            client.follow(session.id(), () -> {
                Optional<TurnId> turnId = starting.get();
                turnId.ifPresent(following::set);
                return turnId;
            }, event -> {
                // After the user has pressed q, drop any further events. The LLM
                // stream keeps producing tokens until the loop checks the cancel
                // flag — without this filter those tokens would still render.
                if (cancelSent.get()) return;
                switch (event) {
                    case TurnEventView.TextDelta t -> {
                        if (inStatus[0]) {
                            // clear the status line and start normal text output
                            System.out.print("\r\033[K");
                            inStatus[0] = false;
                        }
                        System.out.print(t.text());
                        System.out.flush();
                        streamed[0].append(t.text());
                        textActive[0] = !t.text().endsWith("\n");
                        // Track newlines so we can later move the cursor up to clear them.
                        for (int i = 0; i < t.text().length(); i++) {
                            if (t.text().charAt(i) == '\n') streamedLines[0]++;
                        }
                    }
                    case TurnEventView.AskingLlm a -> {
                        endTextLine(textActive, streamedLines);
                        System.out.print("\r\033[K  ⏳ asking llm…");
                        System.out.flush();
                        inStatus[0] = true;
                    }
                    // The model's reasoning: a status line while it lasts, its text is not printed.
                    case TurnEventView.Thinking th -> {
                        endTextLine(textActive, streamedLines);
                        System.out.print("\r\033[K  ⏳ thinking…");
                        System.out.flush();
                        inStatus[0] = true;
                    }
                    case TurnEventView.ToolCallStarted s -> {
                        endTextLine(textActive, streamedLines);
                        String label = truncate(formatArgs(s.arguments()), 60);
                        String status = "  ⚙ " + s.toolName() + (label.isEmpty() ? "" : "(" + label + ")") + "…";
                        System.out.print("\r\033[K" + status);
                        System.out.flush();
                        inStatus[0] = true;
                    }
                    case TurnEventView.ToolCallResult r -> {
                        endTextLine(textActive, streamedLines);
                        toolCallCount[0]++;
                        System.out.print("\r\033[K  ✓ " + r.toolName());
                        System.out.flush();
                        inStatus[0] = true;
                    }
                    // The turn's token counts. Nothing is printed for them:
                    // the REPL has no per-turn footer, and adding one changes
                    // every answer's shape. /memory remains the place to look.
                    case TurnEventView.TurnUsage u -> { }
                    case TurnEventView.Done d -> endOfTurn(inStatus, textActive, streamedLines);
                    case TurnEventView.Failed f -> endOfTurn(inStatus, textActive, streamedLines);
                    case TurnEventView.Cancelled c -> endOfTurn(inStatus, textActive, streamedLines);
                    case TurnEventView.ToolCallFailed f -> {
                        endTextLine(textActive, streamedLines);
                        toolCallCount[0]++;
                        System.out.print("\r\033[K  ✗ " + f.toolName() + ": " + f.error());
                        System.out.flush();
                        inStatus[0] = true;
                    }
                    case TurnEventView.SubAgentStarted s -> {
                        endTextLine(textActive, streamedLines);
                        System.out.println("  \033[90m↳ sub-agent " + s.agentName() + "\033[0m");
                        streamedLines[0]++;
                    }
                    case TurnEventView.SubAgentEvent se -> {
                        endTextLine(textActive, streamedLines);
                        if (inStatus[0]) {
                            System.out.print("\r\033[K");
                            inStatus[0] = false;
                        }
                        int extraLines = renderSubEvent(se, 1);
                        streamedLines[0] += extraLines;
                    }
                    case TurnEventView.SubAgentDone sd -> {
                        endTextLine(textActive, streamedLines);
                        System.out.println("  \033[90m↳ done: " + sd.agentName() + "\033[0m");
                        streamedLines[0]++;
                    }
                    // Asked at the prompt once the turn stands still (answerOpenInterruptions).
                    case TurnEventView.ApprovalRequested ar -> {
                        if (inStatus[0]) { System.out.print("\r\033[K"); inStatus[0] = false; }
                    }
                    // Answered here or elsewhere, or timed out.
                    case TurnEventView.ApprovalResolved resolved -> {
                        System.out.println("\033[90m  approval: " + resolved.resolution() + "\033[0m");
                        streamedLines[0]++;
                    }
                    // A message of the user's that entered the running turn: shown as what the user said.
                    case TurnEventView.Steered st -> {
                        if (inStatus[0]) { System.out.print("\r\033[K"); inStatus[0] = false; }
                        endTextLine(textActive, streamedLines);
                        System.out.println("\033[1m> " + st.text() + "\033[0m");
                        streamedLines[0]++;
                    }
                }
            });
        } catch (Exception e) {
            System.out.println("\n[Error: " + e.getMessage() + "]");
        } finally {
            streamDone.set(true);
            cancelWatcher.interrupt();
        }
        System.out.println();
        if (cancelSent.get()) {
            System.out.println("\033[90m(cancelled)\033[0m");
        }
        if (toolCallCount[0] > 0) {
            System.out.println("\033[90m(" + toolCallCount[0] + " tool call"
                    + (toolCallCount[0] > 1 ? "s" : "") + " executed — use /tool-calls for details)\033[0m");
        }
    }

    /**
     * Spawns a daemon thread that polls {@code System.in.available()} and
     * watches for a {@code q} character followed by a newline. On match, it
     * cancels the turn being followed and sets {@code cancelSent}.
     * The thread exits as soon as {@code streamDone} flips to true (or it is
     * interrupted), discarding any non-{@code q} characters it consumed.
     * <p>
     * Polling avoids the classic problem that {@code System.in.read()} blocks
     * uninterruptibly — we never block on stdin, so the next user prompt after
     * the stream finishes still works as before.
     */
    private Thread startCancelWatcher(AgentClient client, AtomicReference<TurnId> following,
                                       AtomicBoolean streamDone, AtomicBoolean cancelSent) {
        Thread t = new Thread(() -> {
            try {
                while (!streamDone.get() && !Thread.currentThread().isInterrupted()) {
                    if (System.in.available() > 0) {
                        int b = System.in.read();
                        if (b == -1) return;
                        TurnId turnId = following.get();
                        if ((b == 'q' || b == 'Q') && turnId != null && !cancelSent.get()) {
                            try {
                                client.cancel(turnId);
                                cancelSent.set(true);
                            } catch (Exception ex) {
                                // network blip — silently ignore, the stream will end normally
                            }
                        }
                        // Drain any trailing chars on the same line so they don't
                        // pollute the next user prompt.
                        while (System.in.available() > 0) {
                            int x = System.in.read();
                            if (x == '\n' || x == -1) break;
                        }
                    } else {
                        Thread.sleep(100);
                    }
                }
            } catch (InterruptedException | java.io.IOException ignored) {
                // ends the watcher
            }
        }, "cli-cancel-watcher");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /**
     * Prints a compact one-line context bar after each agent response, e.g.:
     *   ctx  [████████░░░░░░░░░░░░]  3,241 / 8,192  39.6%  — use /compress if > 80%
     */
    private void printContextBar(ManagedSession session, AgentClient client) {
        try {
            WorkingMemory memory = client.workingMemory(session.id());
            if (memory.contextWindowTokens().isEmpty()) return;
            int used = memory.totalTokens();
            int max  = memory.contextWindowTokens().getAsInt();
            double pct = 100.0 * used / max;
            String bar   = tokenBar(used, max, 20);
            String color = pct >= 90 ? "\033[31m" : pct >= 70 ? "\033[33m" : "\033[90m";
            String reset = "\033[0m";
            String hint  = pct >= 80 ? "  \033[33m← consider /compress\033[0m" : "";
            System.out.printf("%sctx  [%s]  %,d / %,d tokens  %.1f%%%s%s%n",
                    color, bar, used, max, pct, reset, hint);
        } catch (Exception e) {
            // non-critical — silently skip if stats can't be fetched
        }
    }

    /**
     * Closes the current line of streamed agent text by emitting a newline, so a
     * subsequent status line ({@code ⏳ asking llm}, {@code ⏳ reviewing}, etc.)
     * is rendered on its own line and does not overwrite the just-streamed text.
     * No-op when no text was being printed.
     */
    /** The turn is over, however it ended: the status line goes and the text line is closed. */
    private void endOfTurn(boolean[] inStatus, boolean[] textActive, int[] streamedLines) {
        if (inStatus[0]) {
            System.out.print("\r\033[K");
            inStatus[0] = false;
        }
        endTextLine(textActive, streamedLines);
    }

    private void endTextLine(boolean[] textActive, int[] streamedLines) {
        if (textActive[0]) {
            System.out.println();
            streamedLines[0]++;
            textActive[0] = false;
        }
    }

    /**
     * Renders a sub-agent event as one or more permanent lines (never as a
     * transient status line — sub-agent activity has to coexist with the
     * parent's own status updates without flicker). Recursively unwraps
     * nested {@link TurnEventView.SubAgentEvent}s, increasing the indent each
     * level. Sub-agent {@code TextDelta} / {@code Done} events are
     * intentionally suppressed: the sub-agent's draft answer reaches the
     * parent as a {@code tool_call_result}, so the user sees it once.
     *
     * @return number of lines emitted, so the caller can keep
     *         {@code streamedLines} accurate for any later reviewer-rewrite
     */
    private int renderSubEvent(TurnEventView.SubAgentEvent wrapper, int depth) {
        TurnEventView inner = wrapper.inner();
        // Unwrap nested SubAgentEvents — at depth 2+ the inner is itself a
        // SubAgentEvent. Each level adds indent.
        while (inner instanceof TurnEventView.SubAgentEvent next) {
            inner = next.inner();
            depth++;
        }
        String indent = "  ".repeat(depth) + "↳ ";
        switch (inner) {
            case TurnEventView.AskingLlm a -> {
                System.out.println("\033[90m" + indent + "⏳ asking llm…\033[0m");
                return 1;
            }
            case TurnEventView.ToolCallStarted s -> {
                String label = truncate(formatArgs(s.arguments()), 60);
                System.out.println("\033[90m" + indent + "⚙ " + s.toolName()
                        + (label.isEmpty() ? "" : "(" + label + ")") + "…\033[0m");
                return 1;
            }
            case TurnEventView.ToolCallResult r -> {
                System.out.println("\033[90m" + indent + "✓ " + r.toolName() + "\033[0m");
                return 1;
            }
            case TurnEventView.ToolCallFailed f -> {
                System.out.println("\033[90m" + indent + "✗ " + f.toolName() + ": " + f.error() + "\033[0m");
                return 1;
            }
            case TurnEventView.SubAgentStarted s -> {
                System.out.println("\033[90m" + indent + "sub-agent " + s.agentName() + "\033[0m");
                return 1;
            }
            case TurnEventView.SubAgentDone sd -> {
                System.out.println("\033[90m" + indent + "done: " + sd.agentName() + "\033[0m");
                return 1;
            }
            // Text, thinking and the rest: intentionally suppressed for sub-agent activity.
            default -> { return 0; }
        }
    }

    /**
     * Parses a {@code /delete-message} argument into a {@code [fromSeq, toSeq]} pair.
     * Accepted shapes (case-insensitive for the {@code last/now/end} aliases):
     * <ul>
     *   <li>{@code 5}              — single message {@code seq=5}</li>
     *   <li>{@code 1-10}           — inclusive range</li>
     *   <li>{@code 10-1}           — same as {@code 1-10} (caller normalises order)</li>
     *   <li>{@code 10-last}        — from {@code 10} to the last persisted message</li>
     *   <li>{@code 10-now} / {@code 10-end} — same as {@code 10-last}</li>
     *   <li>{@code last-2}         — the last 2 messages (i.e. {@code (last-1)-last})</li>
     *   <li>{@code last}           — only the very last message</li>
     * </ul>
     * Returns {@code null} when the input cannot be parsed.
     * <p>
     * For aliases that need to know the highest existing sequence number, the
     * session's current history is loaded once via {@code client.loadHistory}.
     */
    private int[] parseDeleteMessageRange(String arg,
                                           ManagedSession session,
                                           ai.mindconnect.cli.agentclient.AgentClient client) {
        if (arg == null || arg.isBlank()) return null;
        String s = arg.trim();

        // Helpers ---------------------------------------------------------
        // We resolve `last` lazily so we don't always pay a loadHistory call.
        int[] cachedLast = {Integer.MIN_VALUE};
        java.util.function.IntSupplier lastSeq = () -> {
            if (cachedLast[0] == Integer.MIN_VALUE) {
                java.util.List<ManagedMessage> hist = client.loadHistory(session.id());
                cachedLast[0] = Math.toIntExact(hist.stream().mapToLong(ManagedMessage::sequence).max().orElse(0));
            }
            return cachedLast[0];
        };

        // No dash → single seq, or bare alias "last" / "now" / "end"
        if (!s.contains("-")) {
            if (isLastAlias(s)) {
                int last = lastSeq.getAsInt();
                if (last <= 0) return null;
                return new int[]{last, last};
            }
            try {
                int n = Integer.parseInt(s);
                return new int[]{n, n};
            } catch (NumberFormatException e) {
                return null;
            }
        }

        String[] parts = s.split("-", 2);
        String left = parts[0].trim();
        String right = parts[1].trim();

        // Special: "last-N" → the last N messages (e.g. "last-2" → seq (last-1) … last)
        if (isLastAlias(left)) {
            try {
                int n = Integer.parseInt(right);
                if (n <= 0) return null;
                int last = lastSeq.getAsInt();
                if (last <= 0) return null;
                int from = Math.max(1, last - n + 1);
                return new int[]{from, last};
            } catch (NumberFormatException e) {
                return null;
            }
        }

        // Generic: <int>-<int|last|now|end>
        int fromSeq;
        try {
            fromSeq = Integer.parseInt(left);
        } catch (NumberFormatException e) {
            return null;
        }
        int toSeq;
        if (isLastAlias(right)) {
            int last = lastSeq.getAsInt();
            if (last <= 0) return null;
            toSeq = last;
        } else {
            try {
                toSeq = Integer.parseInt(right);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new int[]{fromSeq, toSeq};
    }

    private static boolean isLastAlias(String s) {
        if (s == null) return false;
        String t = s.trim().toLowerCase(java.util.Locale.ROOT);
        return t.equals("last") || t.equals("now") || t.equals("end");
    }

    private String formatArgs(java.util.Map<String, Object> args) {
        if (args == null || args.isEmpty()) return "";
        return args.entrySet().stream()
                .map(e -> e.getValue() != null ? e.getValue().toString() : "")
                .filter(v -> !v.isEmpty())
                .findFirst().orElse("");
    }

    private void printBanner() {
        System.out.println("╔══════════════════════════════════════╗");
        System.out.println("║     Mindconnect Agent CLI  v0.1      ║");
        System.out.println("╚══════════════════════════════════════╝");
        System.out.println("Type /help for commands, /quit to exit.");
    }

    /**
     * Renders tool calls extracted from the persisted conversation, joined with
     * their TOOL_RESULT counterparts.
     * <p>
     * Modes (from {@code arg}):
     * <ul>
     *   <li>empty / no arg → tool calls since (and including) the last user message — i.e. the current turn</li>
     *   <li>{@code "all"}  → all tool calls in the conversation</li>
     *   <li>integer        → the last N tool calls</li>
     * </ul>
     */
    private void printToolCallHistory(ManagedSession session, AgentClient client, String arg) {
        List<ManagedMessage> history;
        try {
            history = client.loadHistory(session.id());
        } catch (Exception e) {
            System.out.println("[Failed to load history: " + e.getMessage() + "]");
            return;
        }
        if (history.isEmpty()) {
            System.out.println("[No messages in this session yet.]");
            return;
        }

        // Index the results by the call they answer, so each call is shown with its result.
        java.util.Map<String, ManagedMessage> resultsByCallId = new java.util.HashMap<>();
        for (ManagedMessage m : history) {
            if (m.message().type() == TurnMessage.Type.TOOL_RESULT
                    && m.message().metadata().get("callId") instanceof String id) {
                resultsByCallId.put(id, m);
            }
        }

        // One entry per tool call, in the order they were made.
        record Entry(long seq, String resultMessageId, String time, String toolName,
                     java.util.Map<String, Object> arguments, String result, Long durationMs) {}
        java.util.List<Entry> entries = new java.util.ArrayList<>();
        for (ManagedMessage m : history) {
            for (ToolCall call : m.message().toolCalls()) {
                ManagedMessage resultMsg = call.callId() != null ? resultsByCallId.get(call.callId()) : null;
                String resultText = "(no result yet)";
                long seq = m.sequence();
                String resultMessageId = null;
                Long durationMs = null;
                if (resultMsg != null) {
                    seq = resultMsg.sequence();
                    resultMessageId = resultMsg.id();
                    durationMs = resultMsg.durationMillis().isPresent() ? resultMsg.durationMillis().getAsLong() : null;
                    resultText = resultMsg.message().text();
                }
                entries.add(new Entry(seq, resultMessageId, time(m),
                        call.toolName() != null ? call.toolName() : "(unknown)",
                        call.arguments() != null ? call.arguments() : java.util.Map.of(), resultText, durationMs));
            }
        }

        if (entries.isEmpty()) {
            System.out.println("[No tool calls in this session yet.]");
            return;
        }

        // Decide how many to show.
        java.util.List<Entry> shown;
        String title;
        if (arg == null || arg.isEmpty()) {
            // Default: tool calls executed for the current turn — i.e. since the
            // last USER chat message. If there's no user message yet, show all.
            long lastUserSeq = history.stream()
                    .filter(CliRunner::isFromUser)
                    .mapToLong(ManagedMessage::sequence)
                    .max().orElse(0);
            shown = entries.stream().filter(e -> e.seq() >= lastUserSeq).toList();
            title = lastUserSeq > 0
                    ? "Tool calls since last user message (seq ≥ " + lastUserSeq + ")"
                    : "Tool calls (no user message yet)";
        } else if (arg.equalsIgnoreCase("all")) {
            shown = entries;
            title = "All tool calls (" + entries.size() + ")";
        } else {
            int n;
            try { n = Integer.parseInt(arg); }
            catch (NumberFormatException e) {
                System.out.println("[Usage: /tool-calls  |  /tool-calls all  |  /tool-calls <n>]");
                return;
            }
            if (n <= 0) {
                System.out.println("[Argument must be a positive integer]");
                return;
            }
            shown = entries.size() > n ? entries.subList(entries.size() - n, entries.size()) : entries;
            title = "Last " + shown.size() + " tool call(s) (of " + entries.size() + ")";
        }

        if (shown.isEmpty()) {
            System.out.println("[No tool calls in this scope.]");
            return;
        }

        System.out.println("\n── " + title + " ───────────────────────────");
        for (Entry e : shown) {
            String dur = e.durationMs() != null ? e.durationMs() + "ms" : "—";
            System.out.printf("  seq=%d  [%s]  %s  (%s)%n", e.seq(), e.time(), e.toolName(), dur);
            if (e.resultMessageId() != null) {
                System.out.printf("    msg-id  %s%n", e.resultMessageId());
            }
            e.arguments().forEach((k, v) ->
                    System.out.printf("    arg  %-12s = %s%n", k, truncate(String.valueOf(v), 80)));
            System.out.printf("    result: %s%n", truncate(e.result(), 120));
        }
        System.out.println("── End ──────────────────────────────────");
    }

    /**
     * Renders a one-line summary per message in the conversation, structured for
     * quick scanning (seq, type, role, tokens, optional duration, content preview).
     * Mirrors {@link #printToolCallHistory} but covers all message types.
     * <p>
     * Modes (from {@code arg}):
     * <ul>
     *   <li>empty / no arg → messages of the current turn (since the last user message inclusive)</li>
     *   <li>{@code "all"}  → every message in the conversation</li>
     *   <li>integer        → the last N messages</li>
     * </ul>
     */
    private void printMessageList(ManagedSession session, AgentClient client, String arg) {
        List<ManagedMessage> history;
        try {
            history = client.loadHistory(session.id());
        } catch (Exception e) {
            System.out.println("[Failed to load history: " + e.getMessage() + "]");
            return;
        }
        if (history.isEmpty()) {
            System.out.println("[No messages in this session yet.]");
            return;
        }

        java.util.List<ManagedMessage> shown;
        String title;
        if (arg == null || arg.isEmpty()) {
            long lastUserSeq = history.stream()
                    .filter(CliRunner::isFromUser)
                    .mapToLong(ManagedMessage::sequence)
                    .max().orElse(0);
            shown = history.stream().filter(m -> m.sequence() >= lastUserSeq).toList();
            title = lastUserSeq > 0
                    ? "Messages since last user message (seq ≥ " + lastUserSeq + ")"
                    : "Messages (no user message yet)";
        } else if (arg.equalsIgnoreCase("all")) {
            shown = history;
            title = "All messages (" + history.size() + ")";
        } else {
            int n;
            try { n = Integer.parseInt(arg); }
            catch (NumberFormatException e) {
                System.out.println("[Usage: /messages  |  /messages all  |  /messages <n>]");
                return;
            }
            if (n <= 0) {
                System.out.println("[Argument must be a positive integer]");
                return;
            }
            shown = history.size() > n ? history.subList(history.size() - n, history.size()) : history;
            title = "Last " + shown.size() + " message(s) (of " + history.size() + ")";
        }

        if (shown.isEmpty()) {
            System.out.println("[No messages in this scope.]");
            return;
        }

        System.out.println("\n── " + title + " ───────────────────────────");
        for (ManagedMessage m : shown) {
            String role = isFromUser(m) ? "USER" : "AGENT";
            String type = m.message().type().name();
            String time = time(m);
            String tokens = m.tokens().isPresent() ? m.tokens().getAsInt() + "t" : "—";
            String dur = m.durationMillis().isPresent() ? "  (" + m.durationMillis().getAsLong() + "ms)" : "";
            String compressedTag = shownAs(m) != null ? "  \033[33m[compressed]\033[0m" : "";
            System.out.printf("  seq=%-3d %-12s %-6s [%s]  %s%s%s%n",
                    m.sequence(), type, role, time, tokens, dur, compressedTag);
            String preview = previewFor(m);
            if (!preview.isEmpty()) {
                System.out.println("    " + preview);
            }
        }
        System.out.println("── End ──────────────────────────────────");
    }

    /**
     * Builds a single-line preview for {@link #printMessageList}. CHAT shows raw
     * content; TOOL_CALL summarises the tool name(s); TOOL_RESULT shows the result
     * field if parseable, or falls back to the raw content.
     */
    private String previewFor(ManagedMessage m) {
        TurnMessage message = m.message();
        if (!message.toolCalls().isEmpty()) {
            StringBuilder sb = new StringBuilder("→ ");
            for (int i = 0; i < message.toolCalls().size(); i++) {
                if (i > 0) sb.append(", ");
                ToolCall call = message.toolCalls().get(i);
                sb.append(call.toolName() != null ? call.toolName() : "?");
                java.util.Map<String, Object> args = call.arguments() != null ? call.arguments() : java.util.Map.of();
                if (!args.isEmpty()) {
                    sb.append("(");
                    int k = 0;
                    for (java.util.Iterator<String> names = args.keySet().iterator(); names.hasNext() && k < 2; k++) {
                        if (k > 0) sb.append(", ");
                        String f = names.next();
                        sb.append(f).append("=").append(truncate(String.valueOf(args.get(f)), 40));
                    }
                    if (args.size() > 2) sb.append(", …");
                    sb.append(")");
                }
            }
            return truncate(sb.toString(), 140);
        }
        return truncate(message.text().replace('\n', ' '), 140);
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private void printTools(ManagedAgent agent, AgentClient client) {
        ManagedAgent fresh = client.findAgent(agent.id()).orElse(agent);
        if (fresh.definition().tools().isEmpty()) {
            System.out.println("[No tools configured for this agent.]");
            return;
        }
        System.out.println("\nTools for " + fresh.definition().name() + ":");
        // A tool the agent names is one it may use; the description is the one the agent gives it.
        fresh.definition().tools().forEach(t -> System.out.println("  • " + t.name()
                + (t.metadata().get("description") instanceof String description ? " — " + description : "")));
    }

    /**
     * What the model would be sent now: the instructions, then each message that goes along — said by
     * the user or the agent as {@code CHAT}, else as its kind — with its place in the session, counted
     * from one, and the note the model reads in its place where it is compressed.
     */
    private void printMemory(ManagedSession session, ManagedAgent agent, AgentClient client) {
        WorkingMemory memory = client.workingMemory(session.id());

        System.out.println("\n══ MEMORY / FULL CONTEXT ══════════════════");

        // System prompt
        System.out.println("\n── [SYSTEM PROMPT]  ~" + memory.instructionTokens() + "t ────────────────────────────────");
        System.out.println(memory.instructions());

        if (memory.messages().stream().noneMatch(WorkingMemory.Entry::sent)) {
            System.out.println("\n── [NO MESSAGES IN WINDOW] ──────────────────────────────────────");
        }
        for (int i = 0; i < memory.messages().size(); i++) {
            WorkingMemory.Entry entry = memory.messages().get(i);
            if (!entry.sent()) {
                continue;
            }
            TurnMessage.Type type = entry.message().type();
            String kind = type == TurnMessage.Type.USER || type == TurnMessage.Type.ASSISTANT ? "CHAT" : type.name();
            String role = type == TurnMessage.Type.USER ? "USER" : "AGENT";
            String compressedTag = entry.sentAs() != null ? "  \033[33m[compressed]\033[0m" : "";
            System.out.println("\n── [" + kind + " / " + role + "]  seq=" + (i + 1)
                    + "  ~" + entry.tokens() + "t" + compressedTag + " ──");
            if (entry.sentAs() != null) {
                System.out.println("\033[33m" + entry.sentAs() + "\033[0m");
                System.out.println("\033[90m[original " + entry.message().text().length() + " chars hidden]\033[0m");
            } else {
                System.out.println(entry.message().text());
            }
        }
        OptionalInt window = memory.contextWindowTokens();
        if (window.isPresent()) {
            int total = memory.totalTokens();
            int max   = window.getAsInt();
            double pct = 100.0 * total / max;
            String bar = tokenBar(total, max, 20);
            String color = pct >= 90 ? "\033[31m" : pct >= 70 ? "\033[33m" : "\033[32m";
            String reset = "\033[0m";
            System.out.printf("%n══ TOTAL: ~%d / %,d tokens  %s[%s]%s  %.1f%% ══════════════%n",
                    total, max, color, bar, reset, pct);
        } else {
            System.out.println("\n══ TOTAL: ~" + memory.totalTokens() + " tokens  (context window unknown) ═══════");
        }
    }

    private void compressMemory(ManagedSession session, AgentClient client) {
        System.out.println("\n⏳ Compressing memory…");
        try {
            int compressed = client.compressMemory(session.id());
            if (compressed == 0) {
                System.out.println("[Nothing to compress — conversation already fits within the context window budget.]");
            } else {
                System.out.println("✓ Compressed " + compressed + " message(s) into conversation summary.");
                System.out.println("  Raw messages are preserved. Run /memory to see the new context.");
            }
        } catch (Exception e) {
            System.out.println("[Compress failed: " + e.getMessage() + "]");
        }
    }

    private String tokenBar(int used, int max, int width) {
        int filled = (int) Math.round((double) used / max * width);
        filled = Math.min(filled, width);
        return "█".repeat(filled) + "░".repeat(width - filled);
    }

    /** Whether the message is something said — by the user or the agent — rather than a tool's part. */
    private static boolean isChat(ManagedMessage m) {
        return m.message().type() == TurnMessage.Type.USER || m.message().type() == TurnMessage.Type.ASSISTANT;
    }

    private static boolean isFromUser(ManagedMessage m) {
        return m.message().type() == TurnMessage.Type.USER;
    }

    /** What the model is shown in place of the message; {@code null} when it is shown in full. */
    private static String shownAs(ManagedMessage m) {
        return m.message().metadata().get(SessionStore.COMPRESSED) instanceof String note ? note : null;
    }

    private static String time(ManagedMessage m) {
        return m.sentAt() == null ? "—" : DATE_FMT.format(m.sentAt());
    }

    private void printMessage(ManagedSession session, int sequenceNum, AgentClient client) {
        List<ManagedMessage> history = client.loadHistory(session.id());
        ManagedMessage msg = history.stream()
                .filter(m -> m.sequence() == sequenceNum)
                .findFirst()
                .orElse(null);
        if (msg == null) {
            System.out.println("[No message with sequence=" + sequenceNum + " in this session.]");
            return;
        }
        try {
            System.out.println("\n── message seq=" + sequenceNum + " ──────────────────────────────────────");

            // Metadata header as pretty JSON (no content fields here)
            java.util.Map<String, Object> meta = new java.util.LinkedHashMap<>();
            meta.put("id",             msg.id());
            meta.put("turnId",         msg.message().turnId());
            meta.put("type",           msg.message().type());
            meta.put("sequence",       msg.sequence());
            meta.put("sentAt",         msg.sentAt() == null ? null : msg.sentAt().toString());
            meta.put("tokens",         msg.tokens().isPresent() ? msg.tokens().getAsInt() : null);
            meta.put("durationMillis", msg.durationMillis().isPresent() ? msg.durationMillis().getAsLong() : null);
            if (!msg.message().toolCalls().isEmpty()) {
                meta.put("toolCalls", msg.message().toolCalls());
            }
            if (!msg.message().metadata().isEmpty()) {
                meta.put("metadata", msg.message().metadata());
            }
            System.out.println(prettyMapper.writeValueAsString(meta));

            // Content — printed raw so \n renders as real newlines.
            // If it parses as JSON, pretty-print the JSON; otherwise print the string as-is.
            System.out.println("\n── content ──");
            printFieldValue(msg.message().text());

            if (shownAs(msg) != null) {
                System.out.println("\n── shown to the model instead ──");
                printFieldValue(shownAs(msg));
            }

            System.out.println("────────────────────────────────────────────────────────────");
        } catch (Exception e) {
            System.out.println("[Failed to render message: " + e.getMessage() + "]");
        }
    }

    /**
     * Prints a field value.
     * <ul>
     *   <li>If the value is a JSON object containing a {@code "result"} key (TOOL_RESULT payload),
     *       the envelope is printed as pretty JSON and then the result string is printed separately
     *       so that {@code \n} sequences render as real newlines.</li>
     *   <li>Otherwise, if the value is valid JSON it is pretty-printed.</li>
     *   <li>Otherwise the raw string is printed, which also renders {@code \n} as real newlines.</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    private void printFieldValue(String value) {
        try {
            Object parsed = prettyMapper.readValue(value, Object.class);
            if (parsed instanceof java.util.Map<?, ?> map && map.containsKey("result")) {
                // TOOL_RESULT envelope — print without the result field, then result separately
                java.util.Map<String, Object> envelope = new java.util.LinkedHashMap<>((java.util.Map<String, Object>) map);
                String result = (String) envelope.remove("result");
                if (!envelope.isEmpty()) {
                    System.out.println(prettyMapper.writeValueAsString(envelope));
                }
                System.out.println("\n── result ──");
                System.out.println(result != null ? result : "(null)");
            } else {
                System.out.println(prettyMapper.writeValueAsString(parsed));
            }
        } catch (Exception ignored) {
            // Plain string — print as-is so \n renders as real newlines
            System.out.println(value);
        }
    }

    private void printHelp() {
        System.out.println("Commands:");
        System.out.println("  <message>   — send a message to the current agent");
        System.out.println("  <enter>     — show and answer what the agent or a sub-agent asks (an approval: y/a/n)");
        System.out.println("  /tools      — list tools available to this agent");
        System.out.println("  /tool-calls                    — show tool calls for the current turn (since last user message)");
        System.out.println("  /tool-calls all                — show all tool calls in this session");
        System.out.println("  /tool-calls <n>                — show the last <n> tool calls");
        System.out.println("  /messages                      — show messages for the current turn (since last user message)");
        System.out.println("  /messages all                  — show all messages in this session");
        System.out.println("  /messages <n>                  — show the last <n> messages");
        System.out.println("  /history                       — show the conversation (CHAT messages only)");
        System.out.println("  /history <n>                   — show only the last <n> CHAT pairs");
        System.out.println("  /message <seq>                 — show full details of a message by sequence number");
        System.out.println("  /delete-message <seq>          — delete a single message");
        System.out.println("  /delete-message <from>-<to>    — delete messages in sequence range (inclusive); 10-1 == 1-10");
        System.out.println("  /delete-message <from>-last    — delete from <from> to end (also: -now, -end)");
        System.out.println("  /delete-message last-<n>       — delete the last <n> messages");
        System.out.println("  /memory                        — show full context: system prompt + current window + token usage");
        System.out.println("  /compress   — compress all messages into summary, clear working memory");
        System.out.println("  /cd <dir>   — change the session's working directory (/cd alone clears it)");
        System.out.println("  /add-dir <dir> — let the tools reach another directory by absolute path");
        System.out.println("  /dirs       — show the session's working and additional directories");
        System.out.println("  /new        — start a new session (keep agent)");
        System.out.println("  /sessions   — list and switch to another session");
        System.out.println("  /back       — return to agent selection");
        System.out.println("  /quit       — exit");
    }

    /**
     * Pre-selected entry point computed from the persisted CLI state.
     * If {@link #session} is non-null the main loop drops the user straight into chat.
     * If only {@link #agent} is set the user lands in the session picker for that agent.
     * Both null = normal start at the agent list.
     */
    private record Resume(ManagedAgent agent, ManagedSession session) {
        static Resume none() { return new Resume(null, null); }
    }

    private Resume resolveResume(CliState state, UserId userId, AgentClient client) {
        if (state == null || state.view() == CliState.View.AGENT_LIST || state.lastAgentId() == null) {
            return Resume.none();
        }
        Optional<ManagedAgent> agentOpt = client.findAgent(AgentId.of(state.lastAgentId()));
        if (agentOpt.isEmpty()) {
            // Stale agent — reset and fall back to the main menu.
            stateStore.save(CliState.agentList());
            return Resume.none();
        }
        ManagedAgent agent = agentOpt.get();
        if (state.view() == CliState.View.SESSION_LIST || state.lastSessionId() == null) {
            return new Resume(agent, null);
        }
        String wantedId = state.lastSessionId();
        ManagedSession session = client.listSessions(agent.id(), userId).stream()
                .filter(s -> s.id().value().equals(wantedId))
                .findFirst()
                .orElse(null);
        if (session == null) {
            // Stale session — per spec, fall back to the main menu (not the session list).
            stateStore.save(CliState.agentList());
            return Resume.none();
        }
        return new Resume(agent, session);
    }
}
