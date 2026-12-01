package ai.mindconnect.arch;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WildcardTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;

import javax.lang.model.element.Modifier;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The naming rule for variables (doc/agent/conventions.md): a variable for one thing is singular, by
 * default its type decapitalized ({@code SessionService sessionService}); a plural name is for a list, a
 * set, a map, an array, a stream and the like. Read from the main sources below the directories, parsed
 * with the JDK's compiler tree API, without types resolved: a field, parameter, local or record component
 * counts when its name ends in a plural word and its declared type is one thing.
 *
 * <p>Not reported, since the declaration alone cannot tell one thing from many: a type whose own name
 * is plural ({@code AgentSettings settings}), a collection, array or a holder of one, a string, number,
 * path or other value ({@code String names} is often a joined list), a holder or function
 * ({@code Optional<UserService> users}), a type variable, {@code var} without {@code new}, a lambda
 * parameter without a type, a catch parameter and generated code. A name whose last word only looks
 * plural ({@code status}, {@code args}, {@code millis}) is no plural.
 *
 * <p>The reverse direction too: a field, parameter or record component that holds a list, set, queue or
 * array of things has a plural name ({@code List<LlmConfig> configs}, not {@code config}). A name that says
 * many without a plural ending passes — a collective or mass noun ({@code history}, {@code content}), a
 * participle or adjective naming the role ({@code excluded}, {@code pending}), a phrase with a preposition
 * ({@code toClose}, {@code byModel}) — and so does a varargs parameter: a builder's {@code tool(Tool... tool)}
 * names the part it adds, one or several at a time, and the other varargs methods follow it.
 */
public record PluralNameRule(Path root, Set<String> directories) {

    private static final String MAIN_SOURCES = "src/main/java";

    /** Last camel word of a name (lower case) that ends in "s" but is no plural. */
    private static final Set<String> NOT_PLURAL = Set.of(
            "status", "class", "address", "progress", "access", "process", "success",
            "args", "bytes", "chars", "millis", "nanos", "seconds", "minutes", "hours", "days",
            "props", "params", "details", "contents", "credentials", "metrics",
            "res", "baos", "bais", "dos", "ois", "oos", "gis",
            "micros", "secs", "mins", "hrs", "weeks", "months", "years", "ms", "ns", "tokens",
            "news", "series", "species", "lens", "means", "alias", "canvas", "bias", "atlas", "chaos", "kudos",
            "has", "was", "does", "goes", "yes", "its", "this", "thus", "plus", "always", "perhaps", "sometimes",
            "besides", "towards", "afterwards", "whereas", "unless", "nevertheless",
            "https", "dns", "tls", "aws", "gcs", "sms", "jms", "cors", "wss", "nfs", "ipfs", "pos", "ios", "macos",
            "rss", "gps", "fps", "rps", "qps", "tps", "bps", "kbps", "mbps", "os", "vs",
            "analytics", "statistics", "diagnostics", "semantics", "graphics", "mechanics", "dynamics", "ethics",
            "economics", "mathematics", "logistics", "politics", "physics", "optics", "ops", "devops", "stats");

    /** Conventional plural words tolerated in a variable name that still make a type name plural. */
    private static final Set<String> PLURAL_IN_TYPE = Set.of(
            "args", "params", "props", "details", "contents", "credentials", "metrics", "bytes", "chars", "stats");

    /** Simple type names that hold many things. */
    private static final Set<String> COLLECTION = Set.of(
            "Iterable", "Collection", "List", "Set", "Map", "SortedMap", "NavigableMap", "SortedSet", "NavigableSet",
            "Queue", "Deque", "Stack", "Vector", "Hashtable", "Dictionary", "Enumeration", "Iterator", "ListIterator",
            "Spliterator", "Stream", "IntStream", "LongStream", "DoubleStream", "BaseStream", "Properties", "BitSet",
            "Multimap", "ListMultimap", "SetMultimap", "Multiset", "Table", "Page", "Slice", "Flux", "Publisher",
            "ResultSet", "MultiValueMap", "JsonNode", "ObjectNode", "ArrayNode", "JSONObject", "JSONArray",
            "JsonObject", "JsonArray", "Cache", "LoadingCache", "AsyncCache", "Entries", "Range",
            "JPanel", "JTabbedPane", "JToolBar", "JMenu", "JMenuBar", "JPopupMenu", "Box", "Container");
    private static final List<String> COLLECTION_SUFFIX = List.of(
            "List", "Set", "Map", "Queue", "Deque", "Collection", "Stream", "Array", "Iterator", "Iterable",
            "Multimap", "Multiset", "Table");
    private static final List<String> NO_COLLECTION_SUFFIX = List.of("InputStream", "OutputStream", "PrintStream");

    /** Strings, numbers, times, paths: {@code string} would be no better a name. */
    private static final Set<String> VALUE = Set.of(
            "String", "CharSequence", "StringBuilder", "StringBuffer", "StringJoiner", "Object", "Integer", "Long",
            "Short", "Byte", "Double", "Float", "Boolean", "Character", "Number", "BigDecimal", "BigInteger",
            "AtomicInteger", "AtomicLong", "AtomicBoolean", "LongAdder", "DoubleAdder", "Duration", "Instant",
            "Period", "LocalDate", "LocalDateTime", "LocalTime", "OffsetDateTime", "ZonedDateTime", "Path", "File",
            "URI", "URL", "UUID", "Void");

    /** Holders and functions: the name speaks of what they hold or make. */
    private static final Set<String> HOLDER = Set.of(
            "Optional", "OptionalInt", "OptionalLong", "OptionalDouble", "Supplier", "Consumer", "BiConsumer",
            "Function", "BiFunction", "UnaryOperator", "BinaryOperator", "Predicate", "BiPredicate", "Callable",
            "Runnable", "Comparator", "CompletableFuture", "CompletionStage", "Future", "AtomicReference",
            "ThreadLocal", "InheritableThreadLocal", "ObjectProvider", "Provider", "Lazy", "Mono", "Class",
            "WeakReference", "SoftReference", "Reference", "BooleanSupplier", "IntSupplier", "LongSupplier",
            "DoubleSupplier", "IntFunction", "LongFunction", "DoubleFunction", "ToIntFunction", "ToLongFunction",
            "ToDoubleFunction", "ToIntBiFunction", "ToLongBiFunction", "ToDoubleBiFunction", "IntPredicate",
            "LongPredicate", "DoublePredicate", "IntConsumer", "LongConsumer", "DoubleConsumer", "ObjIntConsumer",
            "ObjLongConsumer", "ObjDoubleConsumer", "IntUnaryOperator", "LongUnaryOperator", "DoubleUnaryOperator",
            "IntBinaryOperator", "LongBinaryOperator", "DoubleBinaryOperator", "IntToLongFunction",
            "IntToDoubleFunction", "LongToIntFunction", "LongToDoubleFunction", "DoubleToIntFunction",
            "DoubleToLongFunction");

    private static final Set<String> KEYWORD = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized",
            "this", "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null",
            "var", "yield", "record", "sealed", "permits", "_");

    /** The kinds of declaration a caller sees: a list named in the singular there misleads beyond the method. */
    private static final Set<String> MANY_KIND = Set.of("field", "record component", "parameter");

    /** Simple type names of a list of things, read in the reverse direction: such a variable has a plural name. */
    private static final Set<String> MANY = Set.of(
            "Iterable", "Collection", "List", "Set", "SortedSet", "NavigableSet", "Queue", "Deque", "Stream",
            "ArrayList", "LinkedList", "HashSet", "LinkedHashSet", "TreeSet", "ArrayDeque", "CopyOnWriteArrayList",
            "CopyOnWriteArraySet", "ConcurrentLinkedQueue", "ConcurrentLinkedDeque", "BlockingQueue",
            "LinkedBlockingQueue", "ArrayBlockingQueue", "Stack", "Vector");

    /**
     * Last words of a name that hold many things without a plural ending: a collective noun
     * ({@code history}, {@code batch}), a mass noun ({@code content}, {@code metadata}), a word made for
     * a list ({@code toolList}), or a role a set plays ({@code seen}, {@code allowed}).
     */
    private static final Set<String> MANY_WORD = Set.of(
            "list", "set", "queue", "deque", "stack", "array", "collection", "batch", "group", "chain", "history",
            "log", "journal", "content", "metadata", "data", "information", "input", "output", "text", "body",
            "payload", "inventory", "catalog", "registry", "index", "pool", "buffer", "backlog", "inbox", "outbox",
            "pipeline", "path", "range", "window", "page", "stream", "sequence", "series", "selection", "family",
            "team", "crew", "staff", "audience", "people", "children", "media", "criteria", "schema", "seen",
            "visited", "allowed", "denied", "blocked", "pending", "done", "known", "remaining", "ordered", "sorted",
            "filtered", "picked", "chosen", "found", "matched", "kept", "dropped", "added", "removed", "changed",
            "loaded", "selected", "offered", "granted", "heard", "said", "sent", "received", "written", "read",
            "queued", "collected", "copied", "trail", "ancestry", "lineage", "argv", "all", "every", "rest",
            "union", "head", "tail", "top", "bottom", "first", "last", "next", "previous", "before", "after",
            "of", "by", "in", "out", "from", "to", "with", "without", "per", "each", "any", "none", "only",
            "inclusive", "exclusive", "infos", "alphabet", "vocabulary", "dictionary", "glossary", "corpus",
            "manifest", "roster", "agenda", "menu", "palette", "toolbox", "toolkit", "suite", "bundle", "package",
            "pack", "mix", "matrix", "grid", "table", "row", "column", "tree", "graph", "map", "cache",
            "for", "into", "within", "here", "around", "more", "older", "gone", "raw", "flat", "extra", "additional",
            "active", "recent", "busy", "silent", "keep", "left", "held", "story", "outline", "prelude", "aggregate",
            "conversation", "episode", "turn", "cc", "bcc", "env", "command", "summary", "built", "shown", "blank", "second");

    /** Words that make a name a phrase about a role ({@code fromConfiguration}, {@code toClose}, {@code byModel}). */
    private static final Set<String> PREPOSITION = Set.of("by", "from", "to", "for", "of", "in", "into", "within");

    private static final String SINGULAR = " (a list with a singular name)";

    private static final Pattern GENERATED = Pattern.compile("@(javax\\.annotation\\.(processing\\.)?)?Generated\\b");

    public PluralNameRule {
        directories = Set.copyOf(directories);
    }

    /**
     * Each plural-named variable of one thing as {@code <file>: <kind> <Type> <name>}, the file relative to
     * the root, sorted; a declaration that occurs twice in a file with the same kind, type and name counts once.
     */
    public Set<String> offences() {
        List<Path> source = new ArrayList<>();
        for (String each : directories.stream().sorted().toList()) {
            List<Path> found = ModuleFileScanner.find(root.resolve(each), dir -> false,
                    file -> file.toString().endsWith(".java") && file.toString().contains("/" + MAIN_SOURCES + "/"));
            if (found.isEmpty()) {
                throw new IllegalStateException("No main sources under " + root.resolve(each));
            }
            source.addAll(found);
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("No Java compiler in this runtime: the check needs a JDK");
        }
        Set<String> offence = new TreeSet<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            for (int from = 0; from < source.size(); from += 300) {
                List<Path> batch = source.subList(from, Math.min(source.size(), from + 300));
                JavacTask task = (JavacTask) compiler.getTask(null, fileManager, diagnostic -> { }, List.of("-proc:none"),
                        null, fileManager.getJavaFileObjectsFromPaths(batch));
                SourcePositions position = Trees.instance(task).getSourcePositions();
                for (CompilationUnitTree unit : task.parse()) {
                    String text = unit.getSourceFile().getCharContent(true).toString();
                    if (isGenerated(unit, text)) {
                        continue;
                    }
                    String file = root.relativize(Path.of(unit.getSourceFile().toUri())).toString().replace('\\', '/');
                    new Finder(unit, position, text, file, offence).scan(unit, null);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the main sources under " + directories, e);
        }
        return offence;
    }

    /**
     * What breaks the rule given the frozen list in {@code frozenFile} (one offence per line as
     * {@link #offences()} writes it, {@code #} starts a comment): every offence not in the list, and every
     * listed one that no longer exists, since the list may only shrink. Empty when all holds.
     */
    public List<String> violations(Path frozenFile) {
        Set<String> frozen = new TreeSet<>();
        try {
            if (Files.exists(frozenFile)) {
                for (String line : Files.readAllLines(frozenFile, StandardCharsets.UTF_8)) {
                    String entry = line.strip();
                    if (!entry.isEmpty() && !entry.startsWith("#")) {
                        frozen.add(entry);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + frozenFile, e);
        }
        Set<String> offence = offences();
        List<String> violation = new ArrayList<>();
        offence.stream().filter(one -> !frozen.contains(one))
                .forEach(one -> violation.add(one + (one.endsWith(SINGULAR) ? ": a list has a plural name"
                        : ": a variable for one thing has a singular name")));
        frozen.stream().filter(one -> !offence.contains(one))
                .forEach(one -> violation.add(one + ": in the frozen list but gone — remove it from " + frozenFile));
        return violation;
    }

    private static boolean isGenerated(CompilationUnitTree unit, String text) {
        int packageAt = text.indexOf("\npackage ");
        String header = packageAt < 0 ? text.substring(0, Math.min(2000, text.length())) : text.substring(0, packageAt);
        return unit.getSourceFile().toUri().getPath().contains("/generated/") || header.contains("DO NOT EDIT")
                || header.contains("Generated by") || header.contains("@generated") || GENERATED.matcher(text).find();
    }

    /** Collects the offences of one compilation unit. */
    private static final class Finder extends TreePathScanner<Void, Void> {

        private final CompilationUnitTree unit;
        private final SourcePositions position;
        private final String text;
        private final String file;
        private final Set<String> offences;

        Finder(CompilationUnitTree unit, SourcePositions position, String text, String file, Set<String> offences) {
            this.unit = unit;
            this.position = position;
            this.text = text;
            this.file = file;
            this.offences = offences;
        }

        @Override
        public Void visitVariable(VariableTree variable, Void unused) {
            String kind = kind(getCurrentPath());
            String name = variable.getName().toString();
            if (kind != null && isPluralName(name)) {
                String type = oneThing(variable, kind, getCurrentPath());
                if (type != null) {
                    offences.add(file + ": " + kind + " " + type + " " + name);
                }
            }
            if (kind != null && MANY_KIND.contains(kind) && isSingularName(name)) {
                String type = many(variable);
                if (type != null) {
                    offences.add(file + ": " + kind + " " + type + " " + name + SINGULAR);
                }
            }
            return super.visitVariable(variable, unused);
        }

        /**
         * The declared type when it is a list, set, queue or array of things (not of bytes or chars, which
         * are one value), else null. A varargs parameter is left alone: a builder's {@code tool(Tool... tool)}
         * names the part it adds, one or several at a time, and so do the other varargs methods.
         */
        private String many(VariableTree variable) {
            Tree type = variable.getType();
            if (type == null || type instanceof IdentifierTree id && id.getName().contentEquals("var")) {
                return null;
            }
            if (isVarargs(variable)) {
                return null;
            }
            boolean many = type instanceof ArrayTypeTree array ? !(array.getType() instanceof PrimitiveTypeTree)
                    : MANY.contains(rawName(type));
            if (!many) {
                return null;
            }
            return text.substring((int) position.getStartPosition(unit, type),
                    (int) position.getEndPosition(unit, type)).replaceAll("\\s+", "");
        }

        /** The kind of declaration, or null for one the rule leaves alone (a catch parameter). */
        private static String kind(TreePath path) {
            Tree parent = path.getParentPath().getLeaf();
            VariableTree variable = (VariableTree) path.getLeaf();
            return switch (parent.getKind()) {
                case CATCH -> null;
                case CLASS, INTERFACE, ENUM, ANNOTATION_TYPE -> "field";
                case RECORD -> variable.getModifiers().getFlags().contains(Modifier.STATIC) ? "field" : "record component";
                case METHOD -> "parameter";
                case LAMBDA_EXPRESSION -> "lambda parameter";
                default -> "local";
            };
        }

        /** The simple type name when the declared type is one thing whose name is singular, else null. */
        private String oneThing(VariableTree variable, String kind, TreePath path) {
            Tree type = variable.getType();
            if (type == null && kind.equals("lambda parameter")) {
                return null;
            }
            if (type == null || type instanceof IdentifierTree id && id.getName().contentEquals("var")) {
                if (!(variable.getInitializer() instanceof NewClassTree created)) {
                    return null;
                }
                type = created.getIdentifier();
            }
            if (type instanceof PrimitiveTypeTree || isCollection(type)) {
                return null;
            }
            String raw = rawName(type);
            if (raw.isEmpty() || VALUE.contains(raw) || HOLDER.contains(raw) || isTypeVariable(raw, path)
                    || raw.length() == 1 || raw.length() == 2 && raw.equals(raw.toUpperCase(Locale.ROOT))
                    || isPluralType(raw)) {
                return null;
            }
            String singular = decapitalize(raw);
            if (singular.equals(variable.getName().toString()) || KEYWORD.contains(singular)) {
                return null;
            }
            return text.substring((int) position.getStartPosition(unit, type),
                    (int) position.getEndPosition(unit, type)).replaceAll("\\s+", "");
        }

        private boolean isVarargs(VariableTree variable) {
            int start = (int) position.getStartPosition(unit, variable.getType());
            int end = (int) position.getEndPosition(unit, variable);
            String declared = start < 0 || end < start ? "" : text.substring(start, end);
            int name = declared.lastIndexOf(variable.getName().toString());
            return name > 0 && declared.substring(0, name).contains("...");
        }

        private static boolean isTypeVariable(String raw, TreePath path) {
            for (TreePath at = path; at != null; at = at.getParentPath()) {
                List<? extends TypeParameterTree> parameter = at.getLeaf() instanceof ClassTree c ? c.getTypeParameters()
                        : at.getLeaf() instanceof MethodTree m ? m.getTypeParameters() : List.of();
                if (parameter.stream().anyMatch(one -> one.getName().contentEquals(raw))) {
                    return true;
                }
            }
            return false;
        }
    }

    // ---------------------------------------------------------------- words and types

    static String lastWord(String name) {
        int underscore = name.lastIndexOf('_');
        String word = underscore >= 0 ? name.substring(underscore + 1) : name;
        int end = word.length();
        int start = end;
        while (start > 0 && !Character.isUpperCase(word.charAt(start - 1))) {
            start--;
        }
        if (start == 0) {
            return word;
        }
        int acronym = start - 1; // an acronym run belongs to the word: "sessionIDs" -> "IDs"
        while (acronym > 0 && Character.isUpperCase(word.charAt(acronym - 1))) {
            acronym--;
        }
        if (start < end && acronym < start - 1) {
            return word.substring(start - 1); // "URLFetchers": the last upper case letter starts the word
        }
        return word.substring(acronym);
    }

    static boolean isPluralWord(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.length() < 3 || !lower.endsWith("s")) {
            return false;
        }
        if (lower.endsWith("ss") || lower.endsWith("us") || lower.endsWith("is")) {
            return false;
        }
        return !NOT_PLURAL.contains(lower);
    }

    /** Whether a name reads as one thing: its last word is no plural and no word that holds many. */
    static boolean isSingularName(String name) {
        if (name.length() < 2 || !Character.isLowerCase(name.charAt(0))) {
            return false;
        }
        String word = lastWord(name).toLowerCase(Locale.ROOT);
        return !word.endsWith("s") && !MANY_WORD.contains(word) && !isParticiple(word) && !hasPluralWord(name);
    }

    /** A participle or adjective names the role a list plays ({@code excluded}, {@code running}), not one thing. */
    private static boolean isParticiple(String word) {
        return word.endsWith("ed") || word.endsWith("ing") || word.endsWith("en") || word.endsWith("able")
                || word.endsWith("told");
    }

    /**
     * {@code toolsWaiting}: a plural word before the last says it is many; {@code costByModel},
     * {@code toClose}: a preposition makes the name a phrase about the role the list plays.
     */
    private static boolean hasPluralWord(String name) {
        for (String word : name.split("(?<=[a-z0-9])(?=[A-Z])")) {
            if (isPluralWord(word) || PREPOSITION.contains(word.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    static boolean isPluralName(String name) {
        return name.length() >= 3 && Character.isLowerCase(name.charAt(0)) && isPluralWord(lastWord(name));
    }

    static boolean isPluralType(String raw) {
        String simple = raw.substring(raw.lastIndexOf('.') + 1);
        String word = lastWord(simple).toLowerCase(Locale.ROOT);
        return PLURAL_IN_TYPE.contains(word) || isPluralWord(word);
    }

    static String decapitalize(String type) {
        if (type.startsWith("OAuth")) {
            return "oauth" + type.substring(5);
        }
        int upper = 0;
        while (upper < type.length() && Character.isUpperCase(type.charAt(upper))) {
            upper++;
        }
        if (upper == 0) {
            return type;
        }
        if (upper == 1) {
            return Character.toLowerCase(type.charAt(0)) + type.substring(1);
        }
        if (upper == type.length()) {
            return type.toLowerCase(Locale.ROOT);
        }
        if (Character.isLowerCase(type.charAt(upper))) {
            return type.substring(0, upper - 1).toLowerCase(Locale.ROOT) + type.substring(upper - 1);
        }
        return type.substring(0, upper).toLowerCase(Locale.ROOT) + type.substring(upper);
    }

    private static String rawName(Tree type) {
        return switch (type) {
            case IdentifierTree id -> id.getName().toString();
            case MemberSelectTree select -> select.getIdentifier().toString();
            case ParameterizedTypeTree parameterized -> rawName(parameterized.getType());
            case AnnotatedTypeTree annotated -> rawName(annotated.getUnderlyingType());
            case null, default -> "";
        };
    }

    private static List<? extends Tree> typeArguments(Tree type) {
        return switch (type) {
            case ParameterizedTypeTree parameterized -> parameterized.getTypeArguments();
            case AnnotatedTypeTree annotated -> typeArguments(annotated.getUnderlyingType());
            default -> List.of();
        };
    }

    /** An array, a collection, or a holder of one ({@code Optional<List<X>>}). */
    private static boolean isCollection(Tree type) {
        if (type == null) {
            return false;
        }
        if (type instanceof ArrayTypeTree) {
            return true;
        }
        String raw = rawName(type);
        if (COLLECTION.contains(raw)) {
            return true;
        }
        if (NO_COLLECTION_SUFFIX.stream().anyMatch(raw::endsWith)) {
            return false;
        }
        if (COLLECTION_SUFFIX.stream().anyMatch(raw::endsWith)) {
            return true;
        }
        return HOLDER.contains(raw) && typeArguments(type).stream()
                .map(argument -> argument instanceof WildcardTree w && w.getBound() != null ? w.getBound() : argument)
                .anyMatch(PluralNameRule::isCollection);
    }
}
