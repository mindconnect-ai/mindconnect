package ai.mindconnect.agent.loop.tool.annotation;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.schema.TypeSchema;

/**
 * One parameter of a tool method: the argument it is in a call — its name, its schema, whether it is
 * required — and how the argument becomes the value the method takes. JSON numbers arrive as whatever
 * {@code Number} the parser chose, so a number is converted, never cast, and one that does not fit an
 * {@code int} fails instead of wrapping around. A {@code ToolCall} parameter is handed the call and is
 * no argument at all.
 */
final class MethodParameter {

    private final String name;
    private final Schema schema;
    private final boolean required;
    private final Function<Object, Object> conversion;

    private MethodParameter(String name, Schema schema, boolean required, Function<Object, Object> conversion) {
        this.name = name;
        this.schema = schema;
        this.required = required;
        this.conversion = conversion;
    }

    /** @throws IllegalArgumentException for a parameter without a name or of a type no argument has */
    static MethodParameter of(Method method, Parameter parameter) {
        if (parameter.getType() == ToolCall.class) {
            return new MethodParameter(null, null, false, call -> call);
        }
        ToolParameter annotation = parameter.getAnnotation(ToolParameter.class);
        String name = annotation != null && !annotation.name().isBlank() ? annotation.name()
                : parameter.isNamePresent() ? parameter.getName() : null;
        if (name == null) {
            throw new IllegalArgumentException(where(method) + ": parameter " + parameter.getName()
                    + " has no name: give it @ToolParameter(name = \"...\") or compile with -parameters");
        }
        Type type = parameter.getParameterizedType();
        boolean optional = parameter.getType() == Optional.class;
        if (optional) type = typeArgument(type, method, name);
        TypeSchema<Object> argument = argumentType(type, method, name);
        Schema schema = argument.schema();
        String description = annotation == null ? ""
                : descriptionOf(annotation.value(), annotation.description(), where(method) + ", parameter " + name);
        if (!description.isEmpty()) schema.description(description);
        Function<Object, Object> convert = argument::valueOf;
        Function<Object, Object> conversion = optional
                ? value -> Optional.ofNullable(value == null ? null : convert.apply(value))
                : convert;
        return new MethodParameter(name, schema, !optional, conversion);
    }

    /** Whether this parameter is an argument of the call rather than the call itself. */
    boolean isArgument() {
        return name != null;
    }

    String name() {
        return name;
    }

    Schema schema() {
        return schema;
    }

    boolean isRequired() {
        return required;
    }

    /** The value the method takes for this parameter in {@code call}. */
    Object valueIn(ToolCall call) {
        // A required argument is there: the call was checked against the schema before.
        return isArgument() ? conversion.apply(call.arguments().get(name)) : call;
    }

    /**
     * What the argument is read as: a scalar, an enum or a list of those. A {@link TypeSchema} also reads records,
     * which a tool argument does not take.
     */
    private static TypeSchema<Object> argumentType(Type type, Method method, String name) {
        try {
            TypeSchema<Object> argument = TypeSchema.of(type);
            Schema element = argument.schema().getType() == Schema.Type.ARRAY ? argument.schema().getItems()
                    : argument.schema();
            if (element != null && element.getType() != Schema.Type.OBJECT) {
                return argument;
            }
        } catch (IllegalArgumentException notDescribed) {
            // the message below says what a tool argument takes, which is less than a schema describes
        }
        throw new IllegalArgumentException(where(method) + ": parameter " + name + " is of type "
                + type.getTypeName() + ", which a tool argument cannot be; it takes String, int, long, double, "
                + "boolean, an enum, a List of those, or an Optional of any of them");
    }

    private static Type typeArgument(Type type, Method method, String name) {
        if (type instanceof ParameterizedType generic) return generic.getActualTypeArguments()[0];
        throw new IllegalArgumentException(where(method) + ": parameter " + name + " needs its element type, such as "
                + "List<String>");
    }

    /**
     * The description an annotation gives as its {@code value} or, beside a {@code name}, as its
     * {@code description}; empty for none.
     *
     * @throws IllegalArgumentException when both are given, since one of them would be lost
     */
    static String descriptionOf(String value, String description, String where) {
        if (!value.isBlank() && !description.isBlank()) {
            throw new IllegalArgumentException(where + " has a description twice, as value and as description; "
                    + "give it once");
        }
        return value.isBlank() ? description.strip() : value.strip();
    }

    static String where(Method method) {
        return method.getDeclaringClass().getSimpleName() + "." + method.getName();
    }
}
