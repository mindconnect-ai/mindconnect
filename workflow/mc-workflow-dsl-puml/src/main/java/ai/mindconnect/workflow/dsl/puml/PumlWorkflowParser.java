package ai.mindconnect.workflow.dsl.puml;

import ai.mindconnect.workflow.domain.*;
import ai.mindconnect.workflow.dsl.puml.spi.DslStepBuilderRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Parses the PlantUML activity-diagram subset described in
 * website/docs/workflow/puml-reference.md into a {@link WorkflowData}; unknown
 * step keywords go to the {@link DslStepBuilderRegistry}, so new step types need
 * no parser change.
 */
public class PumlWorkflowParser {

    private static final String STARTUML = "@startuml";
    private static final String ENDUML = "@enduml";
    private static final String CODE_FENCE = "---code---";

    private final DslStepBuilderRegistry registry;

    /** Uses the ServiceLoader-populated registry. */
    public PumlWorkflowParser() {
        this(new DslStepBuilderRegistry());
    }

    public PumlWorkflowParser(DslStepBuilderRegistry registry) {
        this.registry = registry;
    }

    public WorkflowData parse(String puml) {
        List<String> lines = tokenizeLines(puml);
        Cursor cursor = new Cursor(lines);

        String firstLine = cursor.nextNonEmpty();
        if (firstLine == null || !firstLine.toLowerCase(Locale.ROOT).startsWith(STARTUML)) {
            throw new PumlParseException("Expected @startuml, got: " + firstLine);
        }
        String workflowName = firstLine.substring(STARTUML.length()).trim();

        WorkflowData wf = new WorkflowData();
        if (!workflowName.isEmpty()) {
            wf.setName(workflowName);
        }

        parseBody(cursor, wf, false, null);
        return wf;
    }

    public WorkflowData parse(InputStream in) throws IOException {
        return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }

    public WorkflowData parse(java.nio.file.Path path) throws IOException {
        return parse(java.nio.file.Files.readString(path, StandardCharsets.UTF_8));
    }

    /**
     * Parses steps into {@code target} until a terminating token or EOF; recursive for if/fork/partition.
     *
     * @param insideBlock   when true, stop at else/endif/end fork/} etc.
     * @param pendingNote   note metadata accumulated before this block (for fork)
     * @return the terminating line (e.g. "else", "endif") or null
     */
    private String parseBody(Cursor cursor, BaseStepContainerData target,
                             boolean insideBlock, Map<String, String> pendingNote) {

        if (pendingNote != null) {
            applyNoteMetadata(pendingNote, target);
        }

        while (cursor.hasMore()) {
            String line = cursor.peek();
            if (line == null) break;
            String lower = line.toLowerCase(Locale.ROOT).trim();

            if (insideBlock) {
                if (lower.startsWith("else") || lower.equals("endif")
                        || lower.startsWith("end fork") || lower.equals("}")) {
                    cursor.consume();
                    return lower;
                }
            }

            if (lower.startsWith(ENDUML)) {
                cursor.consume();
                return ENDUML;
            }

            // :input [->] param1, param2;  or  :for [->] items as item ...;
            if (lower.startsWith(":input ") || lower.startsWith(":for ")) {
                cursor.consume();
                int prefixLen = lower.startsWith(":for ") ? ":for".length() : ":input".length();
                String content = stripArrow(line.trim().substring(prefixLen).trim());
                if (content.endsWith(";")) content = content.substring(0, content.length() - 1).trim();
                // Followed by a fork it is for-each config, else the workflow's params.
                String nextLine = cursor.peek();
                if (nextLine != null && nextLine.trim().toLowerCase(Locale.ROOT).startsWith("fork")) {
                    cursor.consume();
                    StepData forEachStep = parseFork(nextLine, cursor, parseForEachInput(content));
                    applyForEachResultVar(cursor, forEachStep);
                    target.addSteps(forEachStep);
                } else {
                    if (target instanceof WorkflowData wd) {
                        for (String p : content.split(",")) {
                            String t = p.trim();
                            if (!t.isEmpty()) wd.addParam(t);
                        }
                    }
                }
                continue;
            }

            // :output [<-] varName;  sets resultFrom
            if (lower.startsWith(":output ")) {
                cursor.consume();
                String content = stripArrow(line.trim().substring(":output".length()).trim());
                if (content.endsWith(";")) content = content.substring(0, content.length() - 1).trim();
                target.setResultFrom(content.trim());
                continue;
            }

            if (lower.startsWith("note ") || lower.equals("note")) {
                cursor.consume();
                Map<String, String> noteMeta = parseNoteBlock(line, cursor);
                // Followed by a fork it configures the for-each, else the current container.
                String nextLine = cursor.peek();
                if (nextLine != null && nextLine.trim().toLowerCase(Locale.ROOT).startsWith("fork")) {
                    cursor.consume();
                    StepData forEachStep = parseFork(nextLine, cursor, noteMeta);
                    applyForEachResultVar(cursor, forEachStep);
                    target.addSteps(forEachStep);
                } else {
                    applyNoteMetadata(noteMeta, target);
                }
                continue;
            }

            // A partition is a sub-workflow.
            if (lower.startsWith("partition ")) {
                cursor.consume();
                // partition Name { or partition "Name" {
                String partitionName = line.trim().substring("partition".length()).trim();
                partitionName = partitionName.replaceAll("\\{.*", "").replaceAll("[\"']", "").trim();
                WorkflowData sub = new WorkflowData();
                sub.setName(partitionName);
                // A brace on its own line is skipped.
                String nextLine = cursor.peek();
                if (nextLine != null && nextLine.trim().equals("{")) {
                    cursor.consume();
                }
                parseBody(cursor, sub, true, null); // stops at "}"
                if (target instanceof WorkflowData wd) {
                    wd.getSubWorkflows().add(sub);
                }
                continue;
            }

            if (lower.startsWith("#params:")) {
                cursor.consume();
                String params = line.substring(line.indexOf(':') + 1).trim();
                for (String p : params.split(",")) {
                    String trimmed = p.trim();
                    if (!trimmed.isEmpty() && target instanceof WorkflowData wd) {
                        wd.addParam(trimmed);
                    }
                }
                continue;
            }
            if (lower.startsWith("#resultfrom:")) {
                cursor.consume();
                target.setResultFrom(line.substring(line.indexOf(':') + 1).trim());
                continue;
            }
            if (lower.startsWith("#workflowtype:")) {
                cursor.consume();
                if (target instanceof WorkflowData wd) {
                    wd.setWorkflowType(line.substring(line.indexOf(':') + 1).trim());
                }
                continue;
            }
            if (lower.startsWith("#foreachresultvar:")) {
                // Handled after the fork.
                cursor.consume();
                continue;
            }

            if (lower.startsWith("sub ")) {
                cursor.consume();
                String subName = line.trim().substring(4).trim();
                WorkflowData sub = new WorkflowData();
                sub.setName(subName);
                parseBody(cursor, sub, true, null); // stops at "end sub"
                if (target instanceof WorkflowData wd) {
                    wd.getSubWorkflows().add(sub);
                }
                continue;
            }

            // Start / stop / end nodes are cosmetic.
            if (lower.equals("start") || lower.equals("stop") || lower.equals("end")) {
                cursor.consume();
                continue;
            }

            if (lower.startsWith("if ") || lower.startsWith("if(")) {
                cursor.consume();
                StepData ifStep = parseIfStatement(line, cursor);
                target.addSteps(ifStep);
                continue;
            }

            // A fork (for-each) without a preceding note.
            if (lower.startsWith("fork")) {
                cursor.consume();
                StepData forEachStep = parseFork(line, cursor, null);
                applyForEachResultVar(cursor, forEachStep);
                target.addSteps(forEachStep);
                continue;
            }

            // Action block: :type name ... ;
            if (lower.startsWith(":")) {
                cursor.consume();
                StepData step = parseActionBlock(line, cursor);
                if (step != null) {
                    // A note right immediately after the action carries multiline code/body
                    applyTrailingNote(cursor, step);
                    target.addSteps(step);
                }
                continue;
            }

            // Arrows and connectors are cosmetic, and unknown lines are skipped.
            if (lower.startsWith("->") || lower.startsWith("-[") || lower.equals("|")) {
                cursor.consume();
                continue;
            }

            cursor.consume();
        }
        return null;
    }

    /** Inline ({@code note right: key = value}) or multi-line up to {@code end note}. */
    private Map<String, String> parseNoteBlock(String firstLine, Cursor cursor) {
        Map<String, String> meta = new LinkedHashMap<>();

        int colon = firstLine.indexOf(':');
        if (colon >= 0) {
            String content = firstLine.substring(colon + 1).trim();
            parseNoteEntry(content, meta);
            return meta;
        }

        while (cursor.hasMore()) {
            String line = cursor.peek().trim();
            if (line.equalsIgnoreCase("end note")) {
                cursor.consume();
                break;
            }
            cursor.consume();
            if (!line.isEmpty()) {
                parseNoteEntry(line, meta);
            }
        }
        return meta;
    }

    /** {@code key: value} or {@code key = value}, whichever separator comes first. */
    private void parseNoteEntry(String line, Map<String, String> meta) {
        int sep = line.indexOf(':');
        int eq = line.indexOf('=');
        if (sep >= 0 && (eq < 0 || sep < eq)) {
            meta.put(line.substring(0, sep).trim().toLowerCase(Locale.ROOT),
                    line.substring(sep + 1).trim());
        } else if (eq >= 0) {
            meta.put(line.substring(0, eq).trim().toLowerCase(Locale.ROOT),
                    line.substring(eq + 1).trim());
        }
    }

    /** For-each entries are ignored here; parseFork applies them. */
    private void applyNoteMetadata(Map<String, String> meta, BaseStepContainerData target) {
        for (Map.Entry<String, String> e : meta.entrySet()) {
            switch (e.getKey()) {
                case "params" -> {
                    if (target instanceof WorkflowData wd) {
                        for (String p : e.getValue().split(",")) {
                            String t = p.trim();
                            if (!t.isEmpty()) wd.addParam(t);
                        }
                    }
                }
                case "resultfrom" -> target.setResultFrom(e.getValue());
                case "workflowtype" -> {
                    if (target instanceof WorkflowData wd) wd.setWorkflowType(e.getValue());
                }
                default -> { }
            }
        }
    }

    /** {@code "-> apiBase"} → {@code "apiBase"}, {@code "<- summary"} → {@code "summary"}. */
    private String stripArrow(String content) {
        if (content.startsWith("->")) return content.substring(2).trim();
        if (content.startsWith("<-")) return content.substring(2).trim();
        return content;
    }

    /**
     * A note block right after an action carries multiline properties: key/value
     * pairs like inline properties, or a bare block that becomes the
     * {@code code} (or, for http, {@code body}) value.
     */
    private void applyTrailingNote(Cursor cursor, StepData step) {
        if (!cursor.hasMore()) return;
        String peek = cursor.peek().trim().toLowerCase(Locale.ROOT);
        if (!peek.startsWith("note ") && !peek.equals("note")) return;

        cursor.consume();
        List<String> noteLines = new ArrayList<>();
        while (cursor.hasMore()) {
            String line = cursor.peek().trim();
            if (line.equalsIgnoreCase("end note")) {
                cursor.consume();
                break;
            }
            cursor.consume();
            if (!line.isEmpty()) noteLines.add(line);
        }

        if (noteLines.isEmpty()) return;

        // Key/value style when the first line starts with "key:" or "key ="
        Map<String, String> props = new LinkedHashMap<>();
        String firstLine = noteLines.get(0);
        int sep = firstLine.indexOf(':');
        int eq = firstLine.indexOf('=');
        boolean isKeyValue = (sep > 0 && (eq < 0 || sep < eq))
                || (eq > 0 && firstLine.substring(0, eq).trim().matches("[a-zA-Z][a-zA-Z0-9]*"));

        if (isKeyValue) {
            // "key:" alone on the first line: the remaining lines are its multiline value
            int firstSep = firstLine.indexOf(':');
            String firstKey = firstSep > 0 ? firstLine.substring(0, firstSep).trim() : "";
            String firstVal = firstSep > 0 ? firstLine.substring(firstSep + 1).trim() : "";
            if (!firstKey.isEmpty() && firstVal.isEmpty() && noteLines.size() > 1) {
                String rawContent = String.join("\n", noteLines.subList(1, noteLines.size()));
                props.put(firstKey.toLowerCase(Locale.ROOT), rawContent);
            } else {
                for (String line : noteLines) {
                    parseNoteEntry(line, props);
                }
            }
        } else {
            String rawContent = String.join("\n", noteLines);
            String propName = inferMultilineProperty(step);
            props.put(propName, rawContent);
        }

        applyNotePropsToStep(step, props);
    }

    private String inferMultilineProperty(StepData step) {
        String type = step.getType();
        return switch (type) {
            case "http" -> "body";
            default -> "code";
        };
    }

    private void applyNotePropsToStep(StepData step, Map<String, String> props) {
        String typeName = step.getType();
        String stepName = step.getName();
        for (Map.Entry<String, String> e : props.entrySet()) {
            String key = e.getKey().toLowerCase(Locale.ROOT);
            String value = e.getValue();
            try {
                applyPropertyToStep(step, key, value);
            } catch (Exception ignored) { }
        }
    }

    private void applyPropertyToStep(StepData step, String key, String value) {
        if (step instanceof CodeData code) {
            switch (key) {
                case "code"                    -> code.setCode(value);
                case "language"                -> code.setLanguage(value);
                case "assign-result", "result" -> code.setAssignResultToVar(value);
                default -> { }
            }
        } else if (step instanceof HttpCallData http) {
            switch (key) {
                case "body"                    -> http.setBody(value);
                case "contenttype"             -> http.setContentType(value);
                case "assign-result", "result" -> http.setAssignResultToVar(value);
                default -> { }
            }
        }
    }

    /** Grammar: {@code loopVar [as runVar] [index indexVar] [parallel]}, for {@link #parseFork}. */
    private Map<String, String> parseForEachInput(String content) {
        Map<String, String> meta = new LinkedHashMap<>();
        String[] tokens = content.split("\\s+");
        for (int i = 0; i < tokens.length; i++) {
            switch (tokens[i].toLowerCase(Locale.ROOT)) {
                case "as" -> { if (i + 1 < tokens.length) meta.put("runvar", tokens[++i]); }
                case "index" -> { if (i + 1 < tokens.length) meta.put("indexvar", tokens[++i]); }
                case "parallel" -> meta.put("parallel", "true");
                default -> {
                    if (i == 0) meta.put("loopover", tokens[i]);
                }
            }
        }
        return meta;
    }

    /** {@code :type name}, then {@code key = val} lines, the last one ending with {@code ;}. */
    private StepData parseActionBlock(String firstLine, Cursor cursor) {
        String header = firstLine.trim().substring(1);
        boolean closedOnHeader = false;
        if (header.endsWith(";")) {
            header = header.substring(0, header.length() - 1).trim();
            closedOnHeader = true;
        }

        String[] parts = header.split("\\s+", 2);
        String typeName = parts[0].trim();
        String stepName = parts.length > 1 ? parts[1].trim() : typeName;

        Map<String, String> props = new LinkedHashMap<>();

        if (!closedOnHeader) {
            collectProperties(cursor, props);
        }

        return buildStep(typeName, stepName, props);
    }

    /**
     * Reads {@code key = value} lines until a standalone {@code ;} or a line
     * ending with {@code ;}.  Strips surrounding quotes from values.
     */
    private void collectProperties(Cursor cursor, Map<String, String> props) {
        List<String> codeLines = null;
        boolean inCodeFence = false;

        while (cursor.hasMore()) {
            String raw = cursor.peek();
            String line = raw.trim();

            if (line.equals(";")) {
                cursor.consume();
                break;
            }

            boolean terminal = line.endsWith(";");
            if (terminal) {
                line = line.substring(0, line.length() - 1).trim();
            }
            cursor.consume();

            if (line.equalsIgnoreCase(CODE_FENCE)) {
                if (!inCodeFence) {
                    inCodeFence = true;
                    codeLines = new ArrayList<>();
                } else {
                    inCodeFence = false;
                    props.put("code", String.join("\n", codeLines));
                    codeLines = null;
                }
                if (terminal) break;
                continue;
            }

            if (inCodeFence) {
                codeLines.add(line);
                if (terminal) break;
                continue;
            }

            int arrow = line.indexOf("->");
            int eq    = line.indexOf('=');
            // Whichever of "->" and "=" comes first, so "result -> varName" works beside "result = varName".
            if (arrow > 0 && (eq < 0 || arrow < eq)) {
                String key   = line.substring(0, arrow).trim();
                String value = unquote(line.substring(arrow + 2).trim());
                props.put(key, value);
            } else if (eq > 0) {
                String key   = line.substring(0, eq).trim();
                String value = unquote(line.substring(eq + 1).trim());
                props.put(key, value);
            }

            if (terminal) break;
        }
    }

    /** Strips surrounding double-quotes and unescapes inner {@code \"} sequences. */
    private String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1).replace("\\\"", "\"");
        }
        return value;
    }

    private StepData buildStep(String typeName, String stepName, Map<String, String> props) {
        // A registered builder wins over the built-in keywords.
        StepData built = registry.buildOrNull(typeName, stepName, props);
        if (built != null) return built;

        return switch (typeName.toLowerCase(Locale.ROOT)) {
            case "halt" -> buildHalt(stepName, props);
            case "jump" -> buildJump(stepName, props);
            case "call" -> buildCall(stepName, props);
            default -> buildGeneric(typeName, stepName, props);
        };
    }

    private HaltData buildHalt(String name, Map<String, String> props) {
        HaltData h = new HaltData();
        h.setName(name);
        for (Map.Entry<String, String> e : props.entrySet()) {
            switch (e.getKey().toLowerCase(Locale.ROOT)) {
                case "condition" -> h.setCondition(e.getValue());
                case "next" -> h.setNext(e.getValue());
                case "returnresult" -> h.setReturnResult(Boolean.parseBoolean(e.getValue()));
                case "returnresultexpression" -> h.setReturnResultExpression(e.getValue());
                case "assign-result", "result" -> h.setAssignResultToVar(e.getValue());
                default -> { }
            }
        }
        return h;
    }

    private JumpToData buildJump(String name, Map<String, String> props) {
        JumpToData j = new JumpToData();
        j.setName(name);
        j.setJumpTo(props.getOrDefault("to", props.get("jumpTo")));
        return j;
    }

    private CallWorkflowData buildCall(String name, Map<String, String> props) {
        CallWorkflowData c = new CallWorkflowData();
        c.setName(name);
        for (Map.Entry<String, String> e : props.entrySet()) {
            switch (e.getKey().toLowerCase(Locale.ROOT)) {
                case "workflow" -> c.setWorkflow(e.getValue());
                case "assign-result", "result" -> c.setAssignResultToVar(e.getValue());
                default -> c.addAssignParam(e.getKey(), e.getValue());
            }
        }
        return c;
    }

    /** Unknown keywords become an {@link AssignVariablesData} holding every property as an assignment. */
    private StepData buildGeneric(String typeName, String stepName, Map<String, String> props) {
        AssignVariablesData assign = new AssignVariablesData();
        assign.setName(stepName.isEmpty() ? typeName : stepName);
        for (Map.Entry<String, String> e : props.entrySet()) {
            if ("assign-result".equalsIgnoreCase(e.getKey()) || "result".equalsIgnoreCase(e.getKey())) {
                assign.setAssignResultToVar(e.getValue());
            } else {
                assign.getVariableAssignments().add(new VariableAssignment(e.getKey(), e.getValue()));
            }
        }
        return assign;
    }

    /** {@code if (condition) then (yes)} … optional {@code else (no)} … {@code endif}. */
    private StepData parseIfStatement(String ifLine, Cursor cursor) {
        String condition = extractParenContent(ifLine);

        IfData ifData = new IfData();
        ifData.setName(generateName("if"));

        BlockData thenBlock = new BlockData();
        thenBlock.setName(ifData.getName() + "_then");
        String terminator = parseBody(cursor, thenBlock, true, null);

        IfData.Condition cond = new IfData.Condition();
        cond.setCondition(condition);
        cond.setThenBlock(thenBlock);
        ifData.setConditions(cond);

        if (terminator != null && terminator.toLowerCase(Locale.ROOT).startsWith("else")) {
            BlockData elseBlock = new BlockData();
            elseBlock.setName(ifData.getName() + "_else");
            parseBody(cursor, elseBlock, true, null); // stops at "endif"
            if (!elseBlock.getSteps().isEmpty()) {
                ifData.setElseBlock(elseBlock);
            }
        }

        return ifData;
    }

    /**
     * Parses a fork block into a {@link ForEachData}. Loop metadata comes from
     * {@code noteMeta} and from tokens on the fork line
     * ({@code fork over items as item index i parallel}), which win.
     */
    private StepData parseFork(String forkLine, Cursor cursor, Map<String, String> noteMeta) {
        ForEachData forEach = new ForEachData();
        forEach.setName(generateName("forEach"));

        if (noteMeta != null) {
            for (Map.Entry<String, String> e : noteMeta.entrySet()) {
                switch (e.getKey()) {
                    case "loopover" -> forEach.setLoopOver(e.getValue());
                    case "runvar" -> forEach.setRunVar(e.getValue());
                    case "indexvar" -> forEach.setIndexVar(e.getValue());
                    case "parallel" -> forEach.setParallel(Boolean.parseBoolean(e.getValue()));
                    default -> { }
                }
            }
        }

        String[] tokens = forkLine.trim().split("\\s+");
        for (int i = 0; i < tokens.length; i++) {
            switch (tokens[i].toLowerCase(Locale.ROOT)) {
                case "over" -> { if (i + 1 < tokens.length) forEach.setLoopOver(tokens[++i]); }
                case "as" -> { if (i + 1 < tokens.length) forEach.setRunVar(tokens[++i]); }
                case "index" -> { if (i + 1 < tokens.length) forEach.setIndexVar(tokens[++i]); }
                case "parallel" -> forEach.setParallel(true);
                default -> { }
            }
        }

        parseForkBody(cursor, forEach);

        return forEach;
    }

    /** Skips {@code fork again} separators: parallel branches merge into one for-each body. */
    private void parseForkBody(Cursor cursor, ForEachData forEach) {
        while (cursor.hasMore()) {
            String line = cursor.peek();
            if (line == null) break;
            String lower = line.trim().toLowerCase(Locale.ROOT);

            if (lower.startsWith("end fork")) {
                cursor.consume();
                break;
            }
            if (lower.equals("fork again")) {
                cursor.consume();
                continue;
            }
            parseBody(cursor, forEach, true, null);
            break;
        }
    }

    /**
     * The for-each's {@code assignResultToVar} comes from an {@code :output}, a
     * note or a {@code #foreachResultVar} right after the fork, past an optional {@code stop}.
     */
    private void applyForEachResultVar(Cursor cursor, StepData forEachStep) {
        if (!(forEachStep instanceof ForEachData forEach)) return;
        if (!cursor.hasMore()) return;
        String peek = cursor.peek().trim().toLowerCase(Locale.ROOT);

        if (peek.equals("stop")) {
            cursor.consume();
            if (!cursor.hasMore()) return;
            peek = cursor.peek().trim().toLowerCase(Locale.ROOT);
        }

        if (peek.startsWith(":output ")) {
            String line = cursor.consume().trim();
            String content = stripArrow(line.substring(":output".length()).trim());
            if (content.endsWith(";")) content = content.substring(0, content.length() - 1).trim();
            forEach.setAssignResultToVar(content);
            return;
        }

        if (peek.startsWith("note ") && peek.contains("foreachresultvar")) {
            String line = cursor.consume().trim();
            int colon = line.indexOf(':');
            if (colon >= 0) {
                String content = line.substring(colon + 1).trim();
                Map<String, String> m = new LinkedHashMap<>();
                parseNoteEntry(content, m);
                String varName = m.get("foreachresultvar");
                if (varName != null) forEach.setAssignResultToVar(varName);
            }
            return;
        }

        if (peek.startsWith("#foreachresultvar:")) {
            String line = cursor.consume().trim();
            String varName = line.substring(line.indexOf(':') + 1).trim();
            forEach.setAssignResultToVar(varName);
        }
    }

    /** The content of the first pair of parentheses, else the whole line. */
    private String extractParenContent(String line) {
        int open = line.indexOf('(');
        int close = line.indexOf(')');
        if (open >= 0 && close > open) {
            return line.substring(open + 1, close).trim();
        }
        return line.trim();
    }

    private int nameCounter = 0;

    private String generateName(String prefix) {
        return prefix + "_" + (++nameCounter);
    }

    /** Drops PlantUML comment lines ({@code '...}). */
    private List<String> tokenizeLines(String puml) {
        List<String> result = new ArrayList<>();
        for (String line : puml.split("\r?\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("'")) continue;
            result.add(trimmed);
        }
        return result;
    }

    private static class Cursor {
        private final List<String> lines;
        private int pos = 0;

        Cursor(List<String> lines) {
            this.lines = lines;
        }

        boolean hasMore() {
            return pos < lines.size();
        }

        /** The next non-blank line, without advancing. */
        String peek() {
            while (pos < lines.size()) {
                String line = lines.get(pos);
                if (!line.isBlank()) return line;
                pos++;
            }
            return null;
        }

        String consume() {
            while (pos < lines.size()) {
                String line = lines.get(pos++);
                if (!line.isBlank()) return line;
            }
            return null;
        }

        String nextNonEmpty() {
            return consume();
        }
    }
}
