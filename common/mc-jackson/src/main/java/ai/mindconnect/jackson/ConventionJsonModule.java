package ai.mindconnect.jackson;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.Optional;

import ai.mindconnect.common.JsonByWireName;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.Version;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.KeyDeserializer;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.Deserializers;
import com.fasterxml.jackson.databind.deser.KeyDeserializers;
import com.fasterxml.jackson.databind.deser.std.StdScalarDeserializer;
import com.fasterxml.jackson.databind.deser.std.StringDeserializer;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.fasterxml.jackson.databind.ser.Serializers;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;

/**
 * Value types in JSON by their shape, so that a record of an API needs no Jackson to be
 * stored as it always was:
 * <ul>
 *   <li>a record of exactly one {@code String} component with a static {@code of(String)}
 *       — an id, an address — is its plain value, as a value and as a map key;</li>
 *   <li>an enum marked {@link JsonByWireName}, with {@code wireName()} and a static {@code fromWire(String)},
 *       is its wire name; an enum with the two methods but without the mark is its {@code name()}, so that
 *       adding {@code fromWire} never changes what is stored;</li>
 *   <li>an {@link Optional} — a record component that may be empty — is its value, or {@code null}
 *       when empty, and reads back empty from {@code null} or a missing property: the form a
 *       nullable component had, so a component that becomes an {@code Optional} keeps what is
 *       stored. Without this Jackson refuses an {@code Optional}.</li>
 * </ul>
 * Without this a mapper writes such a record as {@code {"value": "…"}} and nothing fails.
 *
 * <p>Built into every mapper of {@link JsonMapperFactory}, ahead of the modules it is given:
 * Jackson asks the module registered last first, so an explicit registration of a type wins
 * over the convention. A type that names its JSON value itself ({@code @JsonValue}, also
 * through a mix-in) keeps its own way too. A value the factory refuses fails as Jackson fails
 * a creator that throws.
 */
public final class ConventionJsonModule extends Module {

    private static final ClassValue<Optional<ValueShape>> SHAPES = new ClassValue<>() {
        @Override
        protected Optional<ValueShape> computeValue(Class<?> type) {
            return ValueShape.of(type);
        }
    };

    @Override
    public String getModuleName() {
        return "mindconnect-convention";
    }

    @Override
    public Version version() {
        return Version.unknownVersion();
    }

    @Override
    public void setupModule(SetupContext context) {
        context.addSerializers(new ValueSerializers(false));
        context.addKeySerializers(new ValueSerializers(true));
        context.addDeserializers(new ValueDeserializers());
        context.addKeyDeserializers(new ValueKeyDeserializers());
        new Jdk8Module().setupModule(context);
    }

    /** The shape of {@code type} when the convention covers it and the type does not say otherwise. */
    private static Optional<ValueShape> shapeOf(Class<?> type, BeanDescription description) {
        Optional<ValueShape> shape = SHAPES.get(type);
        if (shape.isEmpty() || description.findJsonValueAccessor() != null) return Optional.empty();
        return shape;
    }

    /** How one type turns into its text and back. */
    private record ValueShape(Class<?> type, Method write, Method read) {

        static Optional<ValueShape> of(Class<?> type) {
            if (type.isRecord()) {
                RecordComponent[] components = type.getRecordComponents();
                if (components.length != 1 || components[0].getType() != String.class) return Optional.empty();
                return factory(type, "of").map(of -> new ValueShape(type, components[0].getAccessor(), of));
            }
            if (type.isEnum() && type.isAnnotationPresent(JsonByWireName.class)) {
                Optional<Method> wireName = method(type, "wireName")
                        .filter(found -> !Modifier.isStatic(found.getModifiers()))
                        .filter(found -> found.getReturnType() == String.class);
                Optional<Method> fromWire = factory(type, "fromWire");
                if (wireName.isPresent() && fromWire.isPresent()) {
                    return Optional.of(new ValueShape(type, wireName.get(), fromWire.get()));
                }
            }
            return Optional.empty();
        }

        private static Optional<Method> factory(Class<?> type, String name) {
            return method(type, name, String.class)
                    .filter(found -> Modifier.isStatic(found.getModifiers()))
                    .filter(found -> found.getReturnType() == type);
        }

        private static Optional<Method> method(Class<?> type, String name, Class<?>... parameters) {
            try {
                Method found = type.getDeclaredMethod(name, parameters);
                if (!Modifier.isPublic(found.getModifiers())) return Optional.empty();
                found.trySetAccessible();
                return Optional.of(found);
            } catch (NoSuchMethodException none) {
                return Optional.empty();
            }
        }

        String text(Object value) {
            return (String) invoke(write, value);
        }

        /** @throws IllegalArgumentException when the factory refuses the text */
        Object value(String text) {
            return invoke(read, null, text);
        }

        private static Object invoke(Method method, Object target, Object... arguments) {
            try {
                return method.invoke(target, arguments);
            } catch (InvocationTargetException thrown) {
                if (thrown.getCause() instanceof RuntimeException failure) throw failure;
                throw new IllegalStateException(thrown.getCause());
            } catch (IllegalAccessException refused) {
                throw new IllegalStateException(refused);
            }
        }
    }

    private static final class ValueSerializers extends Serializers.Base {

        private final boolean key;

        ValueSerializers(boolean key) {
            this.key = key;
        }

        @Override
        public JsonSerializer<?> findSerializer(SerializationConfig config, JavaType type, BeanDescription description) {
            return shapeOf(type.getRawClass(), description).map(shape -> new ValueSerializer(shape, key)).orElse(null);
        }
    }

    private static final class ValueSerializer extends StdSerializer<Object> {

        private final transient ValueShape shape;
        private final boolean key;

        ValueSerializer(ValueShape shape, boolean key) {
            super(Object.class);
            this.shape = shape;
            this.key = key;
        }

        @Override
        public void serialize(Object value, JsonGenerator out, SerializerProvider provider) throws IOException {
            if (key) {
                out.writeFieldName(shape.text(value));
            } else {
                out.writeString(shape.text(value));
            }
        }
    }

    private static final class ValueDeserializers extends Deserializers.Base {

        @Override
        public JsonDeserializer<?> findBeanDeserializer(JavaType type, DeserializationConfig config,
                                                        BeanDescription description) {
            return shapeOf(type.getRawClass(), description).map(ValueDeserializer::new).orElse(null);
        }

        @Override
        public JsonDeserializer<?> findEnumDeserializer(Class<?> type, DeserializationConfig config,
                                                        BeanDescription description) {
            return shapeOf(type, description).map(ValueDeserializer::new).orElse(null);
        }
    }

    private static final class ValueDeserializer extends StdScalarDeserializer<Object> {

        private final transient ValueShape shape;

        ValueDeserializer(ValueShape shape) {
            super(shape.type());
            this.shape = shape;
        }

        @Override
        public Object deserialize(JsonParser in, DeserializationContext context) throws IOException {
            String text = StringDeserializer.instance.deserialize(in, context);
            try {
                return shape.value(text);
            } catch (IllegalArgumentException refused) {
                throw ValueInstantiationException.from(in, "Cannot construct instance of `" + shape.type().getName()
                        + "`, problem: " + refused.getMessage(), context.constructType(shape.type()), refused);
            }
        }
    }

    private static final class ValueKeyDeserializers implements KeyDeserializers {

        @Override
        public KeyDeserializer findKeyDeserializer(JavaType type, DeserializationConfig config,
                                                   BeanDescription description) {
            return shapeOf(type.getRawClass(), description).map(ValueKeyDeserializer::new).orElse(null);
        }
    }

    private static final class ValueKeyDeserializer extends KeyDeserializer {

        private final ValueShape shape;

        ValueKeyDeserializer(ValueShape shape) {
            this.shape = shape;
        }

        @Override
        public Object deserializeKey(String key, DeserializationContext context) throws IOException {
            try {
                return shape.value(key);
            } catch (IllegalArgumentException refused) {
                return context.handleWeirdKey(shape.type(), key, refused.getMessage());
            }
        }
    }
}
