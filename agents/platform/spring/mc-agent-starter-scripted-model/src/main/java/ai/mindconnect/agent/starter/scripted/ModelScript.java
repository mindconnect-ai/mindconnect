package ai.mindconnect.agent.starter.scripted;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What a user message tells {@link ScriptedChatModel} to do, one step per round of the turn: the
 * message is a script when its first line is {@value #MARKER}, and each line after it is a step.
 * The syntax is in the module's README; a line the syntax does not know is refused here, so a typo
 * fails the turn with a message instead of answering something unexpected.
 *
 * @param steps the rounds in order; the last one repeats when it is a {@link Step.Kind#LOOP}
 */
record ModelScript(List<Step> steps) {

    static final String MARKER = "#script";

    /** What the model does in one round. */
    record Step(Kind kind, List<Call> calls, String text, int chunks, long pauseMillis, long holdMillis,
                int status) {

        enum Kind { CALL, LOOP, ANSWER, FAIL }

        static Step answer(String text) {
            return new Step(Kind.ANSWER, List.of(), text, 0, 0, 0, 0);
        }

        Step held(long millis) {
            return new Step(kind, calls, text, chunks, pauseMillis, millis, status);
        }

        Step withCall(Call call) {
            List<Call> more = new ArrayList<>(calls);
            more.add(call);
            return new Step(kind, List.copyOf(more), text, chunks, pauseMillis, holdMillis, status);
        }

        boolean callsTools() {
            return kind == Kind.CALL || kind == Kind.LOOP;
        }
    }

    /** One tool call: the tool's name and its arguments as JSON. */
    record Call(String tool, String argumentsJson) {
    }

    /**
     * The script of a user message; empty when the message is none.
     *
     * @throws IllegalArgumentException naming the line the syntax does not know
     */
    static Optional<ModelScript> parse(String message) {
        List<String> lines = message.strip().lines().map(String::strip).toList();
        if (lines.isEmpty() || !lines.get(0).equals(MARKER)) {
            return Optional.empty();
        }
        List<Step> steps = new ArrayList<>();
        long hold = 0;
        for (String line : lines.subList(1, lines.size())) {
            if (line.isEmpty()) {
                continue;
            }
            String[] words = line.split("\\s+", 2);
            String rest = words.length > 1 ? words[1] : "";
            switch (words[0]) {
                case "hold" -> {
                    hold = number(rest, line);
                    continue;
                }
                case "+call" -> {
                    if (steps.isEmpty() || !steps.getLast().callsTools()) {
                        throw new IllegalArgumentException("'+call' adds to a call step: " + line);
                    }
                    steps.set(steps.size() - 1, steps.getLast().withCall(call(rest, line)));
                    continue;
                }
                case "call" -> steps.add(new Step(Step.Kind.CALL, List.of(call(rest, line)), null, 0, 0, 0, 0));
                case "loop" -> steps.add(new Step(Step.Kind.LOOP, List.of(call(rest, line)), null, 0, 0, 0, 0));
                case "answer" -> steps.add(Step.answer(rest));
                case "stream" -> steps.add(stream(rest, line));
                case "fail" -> steps.add(fail(rest, line));
                default -> throw new IllegalArgumentException("Unknown script line: " + line);
            }
            if (hold > 0) {
                steps.set(steps.size() - 1, steps.getLast().held(hold));
                hold = 0;
            }
        }
        return Optional.of(new ModelScript(List.copyOf(steps)));
    }

    /** The step of a round counted from 0; past the end, a loop repeats and anything else says the script is over. */
    Step stepAt(int round) {
        if (round < steps.size()) {
            return steps.get(round);
        }
        if (!steps.isEmpty() && steps.getLast().kind() == Step.Kind.LOOP) {
            return steps.getLast();
        }
        return Step.answer("The script has ended.");
    }

    private static Call call(String rest, String line) {
        String[] parts = rest.split("\\s+", 2);
        if (parts[0].isEmpty()) {
            throw new IllegalArgumentException("A call names a tool: " + line);
        }
        return new Call(parts[0], parts.length > 1 ? parts[1] : "{}");
    }

    private static Step stream(String rest, String line) {
        String[] parts = rest.split("\\s+", 3);
        if (parts.length < 3) {
            throw new IllegalArgumentException("stream <chunks> <millis> <text>: " + line);
        }
        return new Step(Step.Kind.ANSWER, List.of(), parts[2], (int) number(parts[0], line), number(parts[1], line),
                0, 0);
    }

    private static Step fail(String rest, String line) {
        String[] parts = rest.split("\\s+", 2);
        if (parts.length < 2) {
            throw new IllegalArgumentException("fail <status> <message>: " + line);
        }
        return new Step(Step.Kind.FAIL, List.of(), parts[1], 0, 0, 0, (int) number(parts[0], line));
    }

    private static long number(String text, String line) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a number in: " + line, e);
        }
    }
}
