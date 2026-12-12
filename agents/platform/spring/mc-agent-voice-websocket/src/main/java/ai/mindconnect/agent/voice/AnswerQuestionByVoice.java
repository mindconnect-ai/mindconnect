package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Whether a voice conversation asks aloud what its turn waits for — a tool approval, a question to the
 * user — and takes the next utterance as the answer. Kept in the agent's metadata under
 * {@code voice.answerQuestionByVoice}; off unless it says {@code enabled: true}. What it leaves out is
 * the built-in default.
 *
 * <p>An approval is decided by fixed words, no model ({@link #decide}): what is said, lowercased and
 * without punctuation, is a yes when it starts with a yes word, names no no word and is at most
 * {@link #MOST_WORDS} words long; a no when it starts with a no word and is as short; anything else
 * is not understood. A transcript the speech-to-text model made up out of noise thus never approves.
 *
 * @param enabled          whether questions are asked and answered by voice
 * @param approvalQuestion what is said for a tool approval; {@code {tool}} stands for the tool's name
 * @param yesWords         words or phrases that approve
 * @param noWords          words or phrases that refuse
 * @param notUnderstood    what is said when an answer to an approval is neither
 */
public record AnswerQuestionByVoice(boolean enabled, String approvalQuestion, List<String> yesWords,
                                    List<String> noWords, String notUnderstood) {

    /** The key in the agent's {@code voice} setting this is kept under. */
    public static final String KEY = "answerQuestionByVoice";
    /** The longest answer that still counts as a clear yes or no, in words. */
    static final int MOST_WORDS = 6;

    private static final String APPROVAL_QUESTION = "Darf ich {tool} ausführen? Ja oder nein?";
    private static final String NOT_UNDERSTOOD = "Das habe ich nicht verstanden. Ja oder nein?";
    private static final List<String> YES_WORDS = List.of("ja", "jawohl", "klar", "gerne", "okay", "ok",
            "mach das", "yes", "yeah", "sure");
    private static final List<String> NO_WORDS = List.of("nein", "nee", "nicht", "stopp", "lass das", "no",
            "nope", "not", "stop");

    /** What an answer to an approval decides. */
    public enum Decision { YES, NO, UNCLEAR }

    public AnswerQuestionByVoice {
        approvalQuestion = blank(approvalQuestion) ? APPROVAL_QUESTION : approvalQuestion.strip();
        yesWords = yesWords == null || yesWords.isEmpty() ? YES_WORDS : List.copyOf(yesWords);
        noWords = noWords == null || noWords.isEmpty() ? NO_WORDS : List.copyOf(noWords);
        notUnderstood = blank(notUnderstood) ? NOT_UNDERSTOOD : notUnderstood.strip();
    }

    /** Off, with the built-in sentences and words. */
    public static AnswerQuestionByVoice of() {
        return new AnswerQuestionByVoice(false, null, null, null, null);
    }

    /** The setting of an agent, from its metadata; off where it says nothing. */
    public static AnswerQuestionByVoice ofAgent(Map<String, Object> metadata) {
        return metadata != null && metadata.get("voice") instanceof Map<?, ?> voice ? read(voice.get(KEY)) : of();
    }

    /** How the agent of the session takes answers by voice; off for a session without an agent of its own. */
    static AnswerQuestionByVoice ofSession(PluginRegistry registry, SessionId sessionId) {
        return registry.find(SessionManagement.class).flatMap(sessions -> sessions.findSession(sessionId))
                .flatMap(ManagedSession::agent)
                .map(agent -> ofAgent(agent.definition().metadata()))
                .orElseGet(AnswerQuestionByVoice::of);
    }

    /** The setting as stored under {@link #KEY}; what it leaves out, or cannot be read, is the default. */
    public static AnswerQuestionByVoice read(Object stored) {
        if (!(stored instanceof Map<?, ?> map)) return of();
        return new AnswerQuestionByVoice(Boolean.TRUE.equals(map.get("enabled")) || "true".equals(map.get("enabled")),
                text(map.get("approvalQuestion")), words(map.get("yesWords")), words(map.get("noWords")),
                text(map.get("notUnderstood")));
    }

    /**
     * As stored under {@link #KEY}: the field names of the record. What is the built-in default is left
     * out, so the stored map says only what was chosen.
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("enabled", enabled);
        if (!approvalQuestion.equals(APPROVAL_QUESTION)) map.put("approvalQuestion", approvalQuestion);
        if (!yesWords.equals(YES_WORDS)) map.put("yesWords", yesWords);
        if (!noWords.equals(NO_WORDS)) map.put("noWords", noWords);
        if (!notUnderstood.equals(NOT_UNDERSTOOD)) map.put("notUnderstood", notUnderstood);
        return map;
    }

    public AnswerQuestionByVoice withEnabled(boolean enabled) {
        return new AnswerQuestionByVoice(enabled, approvalQuestion, yesWords, noWords, notUnderstood);
    }

    public AnswerQuestionByVoice withApprovalQuestion(String approvalQuestion) {
        return new AnswerQuestionByVoice(enabled, approvalQuestion, yesWords, noWords, notUnderstood);
    }

    public AnswerQuestionByVoice withYesWords(List<String> yesWords) {
        return new AnswerQuestionByVoice(enabled, approvalQuestion, yesWords, noWords, notUnderstood);
    }

    public AnswerQuestionByVoice withNoWords(List<String> noWords) {
        return new AnswerQuestionByVoice(enabled, approvalQuestion, yesWords, noWords, notUnderstood);
    }

    public AnswerQuestionByVoice withNotUnderstood(String notUnderstood) {
        return new AnswerQuestionByVoice(enabled, approvalQuestion, yesWords, noWords, notUnderstood);
    }

    /** Whether the question can be answered by voice: a tool approval or a question to the user. */
    public static boolean answerable(Interruption interruption) {
        return interruption.toolApproval().isPresent() || interruption.question().isPresent();
    }

    /**
     * What is said to ask {@code interruption}: the approval sentence, the tool's name in it spoken as
     * words ({@code delete_file} as "delete file"), or the question itself.
     */
    public String question(Interruption interruption) {
        return interruption.question().orElseGet(() -> approvalQuestion.replace("{tool}",
                interruption.call().toolName().replaceAll("[_\\-.]+", " ").strip()));
    }

    /**
     * The answer {@code said} gives to {@code question}: to a question to the user the words themselves,
     * to an approval a yes or a no — the no with the words as its note —, and {@code null} where it
     * decides neither.
     */
    public InterruptionAnswer answer(Interruption question, String said) {
        if (question.question().isPresent()) return InterruptionAnswer.text(question.id(), said);
        return switch (decide(said)) {
            case YES -> InterruptionAnswer.approve(question.id());
            case NO -> InterruptionAnswer.reject(question.id(), said);
            case UNCLEAR -> null;
        };
    }

    /** What {@code said} decides about an approval — see the class comment. */
    public Decision decide(String said) {
        String heard = normal(said);
        if (heard.isEmpty() || heard.split(" ").length > MOST_WORDS) return Decision.UNCLEAR;
        if (startsWithAny(heard, yesWords) && noWords.stream().noneMatch(word -> names(heard, word))) {
            return Decision.YES;
        }
        return startsWithAny(heard, noWords) ? Decision.NO : Decision.UNCLEAR;
    }

    /** Lowercase, every character that is not a letter or a digit a space, single spaces, trimmed. */
    static String normal(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder();
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            out.append(Character.isLetterOrDigit(c) ? c : ' ');
        }
        return out.toString().trim().replaceAll(" +", " ");
    }

    private static boolean startsWithAny(String heard, List<String> words) {
        return words.stream().map(AnswerQuestionByVoice::normal)
                .anyMatch(word -> !word.isEmpty() && (heard.equals(word) || heard.startsWith(word + " ")));
    }

    /** Whether {@code word} is in {@code heard} as whole words. */
    private static boolean names(String heard, String word) {
        String normal = normal(word);
        return !normal.isEmpty() && (" " + heard + " ").contains(" " + normal + " ");
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    private static String text(Object value) {
        return value instanceof String text ? text : null;
    }

    private static List<String> words(Object value) {
        if (!(value instanceof List<?> list)) return null;
        List<String> words = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String word && !word.isBlank()) words.add(word.strip());
        }
        return words;
    }
}
