package ai.mindconnect.agent.loop.tool.annotation;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.schema.SchemaValidator;

/**
 * One {@link ToolMethod} as a tool, made from a method reference:
 *
 * <pre>{@code
 * Clock clock = new Clock();
 * Tool currentTime = MethodTool.of(clock::currentTime);
 * Tool now = MethodTool.of(Clock::now);   // a static method
 * }</pre>
 *
 * Its schema is what the signature says, every argument required but an {@code Optional} one; a call is
 * checked against it before the method runs, as {@code Tool.of} does, so the method reads what the
 * schema promises. A {@code ToolOutput} the method returns is taken as it is, anything else is the
 * result as its {@code String.valueOf}; what the method throws is a failed result with its message.
 * Everything wrong with the method fails when the tool is made, never when the model calls it. Methods
 * and classes need not be public.
 */
public final class MethodTool implements Tool {

    private final Object target;
    private final Method method;
    private final List<MethodParameter> parameters;
    private final Schema schema;
    private final ToolDefinition definition;

    /**
     * The tool that calls {@code method} on {@code target}, or on nothing for a static method.
     *
     * @throws IllegalArgumentException when {@code method} carries no {@link ToolMethod}, has no description,
     *                                  returns {@code void}, or has a parameter without a name or of a
     *                                  type no argument has
     */
    public MethodTool(Object target, Method method) {
        ToolMethod annotation = method.getAnnotation(ToolMethod.class);
        String where = MethodParameter.where(method);
        if (annotation == null) {
            throw new IllegalArgumentException(where + " carries no @ToolMethod; a method is a tool with "
                    + "@ToolMethod(\"what it does\")");
        }
        if (method.getReturnType() == void.class) {
            throw new IllegalArgumentException(where + " returns void; a tool method returns what the model "
                    + "reads: a String, a ToolOutput, or any value, read as its String.valueOf");
        }
        String description = MethodParameter.descriptionOf(annotation.value(), annotation.description(), where);
        if (description.isEmpty()) {
            throw new IllegalArgumentException(where + " has no description; the model reads it to decide "
                    + "when to call the tool: @ToolMethod(\"what it does\")");
        }
        this.target = target;
        this.method = method;
        this.parameters = Arrays.stream(method.getParameters()).map(each -> MethodParameter.of(method, each)).toList();
        Schema object = Schema.object();
        parameters.stream().filter(MethodParameter::isArgument).forEach(each -> object.prop(each.name(), each.schema()));
        object.require(parameters.stream().filter(each -> each.isArgument() && each.isRequired())
                .map(MethodParameter::name).toArray(String[]::new));
        this.schema = object;
        String name = annotation.name().isBlank() ? snakeCase(method.getName()) : annotation.name();
        this.definition = ToolDefinition.of(name, description, object);
        method.setAccessible(true);
    }

    /** The tool of a method without arguments, such as {@code clock::now}. */
    public static <R> MethodTool of(NoArgumentMethod<R> method) {
        return MethodReferenceReader.toolOf(method);
    }

    /** The tool of a method with one argument, such as {@code clock::currentTime}. */
    public static <A, R> MethodTool of(OneArgumentMethod<A, R> method) {
        return MethodReferenceReader.toolOf(method);
    }

    /** The tool of a method with two arguments. */
    public static <A, B, R> MethodTool of(TwoArgumentMethod<A, B, R> method) {
        return MethodReferenceReader.toolOf(method);
    }

    /** The tool of a method with three arguments. */
    public static <A, B, C, R> MethodTool of(ThreeArgumentMethod<A, B, C, R> method) {
        return MethodReferenceReader.toolOf(method);
    }

    /** The tool of a method with four arguments; a method with more is a tool by {@link MethodToolResolver}. */
    public static <A, B, C, D, R> MethodTool of(FourArgumentMethod<A, B, C, D, R> method) {
        return MethodReferenceReader.toolOf(method);
    }

    @Override
    public ToolDefinition definition() {
        return definition;
    }

    /** What the method's {@link ToolMethod#needsApproval()} says. */
    @Override
    public boolean needsApproval() {
        return method.getAnnotation(ToolMethod.class).needsApproval();
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        List<String> wrong = SchemaValidator.validate(schema, call.arguments());
        if (!wrong.isEmpty()) {
            return ToolOutput.failed("Error: the arguments do not fit the tool — " + String.join("; ", wrong));
        }
        try {
            Object result = method.invoke(target, parameters.stream().map(each -> each.valueIn(call)).toArray());
            return result instanceof ToolOutput output ? output : ToolOutput.ok(String.valueOf(result));
        } catch (InvocationTargetException e) {
            return failed(e.getCause());
        } catch (IllegalAccessException | RuntimeException e) {
            // A conversion that did not fit, such as a number too large for an int.
            return failed(e);
        }
    }

    private static ToolOutput failed(Throwable thrown) {
        return ToolOutput.failed(thrown.getMessage() != null ? thrown.getMessage() : thrown.getClass().getSimpleName());
    }

    /** {@code currentTime} as {@code current_time}, {@code readURLFor} as {@code read_url_for}. */
    static String snakeCase(String name) {
        StringBuilder snake = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char letter = name.charAt(i);
            boolean wordStart = Character.isUpperCase(letter) && i > 0
                    && (!Character.isUpperCase(name.charAt(i - 1))
                        || i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1)));
            if (wordStart) snake.append('_');
            snake.append(Character.toLowerCase(letter));
        }
        return snake.toString();
    }
}
