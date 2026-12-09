package ai.mindconnect.schema;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The {@link Schema} of a Java type, and the value of that type read back from what the schema
 * describes — parsed JSON as maps, lists, strings, numbers and booleans. One class for both, so a
 * type has exactly the schema its values are read with.
 *
 * <p>It takes {@code String}, {@code int}, {@code long}, {@code double}, {@code boolean} (and their
 * boxes), an enum, a {@code List} of any of them, and records or simple classes of those: a record by
 * its components, a class with a no-argument constructor by its instance fields. Every component or
 * field is required but one declared {@code Optional}. An object allows no properties beyond its own,
 * so a model that writes one learns it from the schema rather than from a lost value.
 */
public final class TypeSchema<T> {

    private final Schema schema;
    private final Function<Object, Object> conversion;

    private TypeSchema(Schema schema, Function<Object, Object> conversion) {
        this.schema = schema;
        this.conversion = conversion;
    }

    /** @throws IllegalArgumentException for a type, or a part of it, that no schema here describes */
    public static <T> TypeSchema<T> of(Class<T> type) {
        return new Mapping(type.getSimpleName()).typeSchema(type);
    }

    /** As {@link #of(Class)}, for a generic type such as {@code List<String>}. */
    public static TypeSchema<Object> of(Type type) {
        return new Mapping(type.getTypeName()).typeSchema(type);
    }

    public Schema schema() {
        return schema;
    }

    /**
     * The value {@code json} stands for. A number is converted, never cast, and one that does not fit
     * an {@code int} fails instead of wrapping around.
     *
     * @throws IllegalArgumentException naming everything in {@code json} that does not fit the schema
     */
    @SuppressWarnings("unchecked")
    public T valueOf(Object json) {
        List<String> errors = SchemaValidator.validate(schema, json);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", errors));
        }
        return (T) conversion.apply(json);
    }

    /** One mapping of a type, with the record and class types it is inside of, which must not recur. */
    private static final class Mapping {

        private final String root;
        private final Set<Class<?>> enclosingTypes = new HashSet<>();

        Mapping(String root) {
            this.root = root;
        }

        <T> TypeSchema<T> typeSchema(Type type) {
            Schema schema = schemaOf(type, root);
            return new TypeSchema<>(schema, conversionOf(type));
        }

        private Schema schemaOf(Type type, String path) {
            if (type instanceof ParameterizedType generic && generic.getRawType() == List.class) {
                return Schema.array(schemaOf(generic.getActualTypeArguments()[0], path + "[]"));
            }
            if (type == String.class) return Schema.string();
            if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
                return Schema.integer();
            }
            if (type == double.class || type == Double.class) return Schema.number();
            if (type == boolean.class || type == Boolean.class) return Schema.bool();
            if (type instanceof Class<?> enumType && enumType.isEnum()) {
                return Schema.enumOf(Arrays.stream(enumType.getEnumConstants()).map(each -> ((Enum<?>) each).name())
                        .toArray(String[]::new));
            }
            if (type instanceof Class<?> objectType && isObject(objectType)) {
                return objectSchema(objectType, path);
            }
            throw new IllegalArgumentException(path + " is of type " + type.getTypeName() + ", which a schema here "
                    + "cannot describe; it takes String, int, long, double, boolean, an enum, a List, a record or "
                    + "a class with a no-argument constructor of those, and an Optional of any of them as a "
                    + "component or field");
        }

        private Schema objectSchema(Class<?> type, String path) {
            if (!enclosingTypes.add(type)) {
                throw new IllegalArgumentException(path + " refers to itself (" + type.getSimpleName()
                        + "), which a schema here cannot describe");
            }
            Schema object = Schema.object();
            for (Property property : properties(type)) {
                boolean optional = property.isOptional();
                object.prop(property.name(), schemaOf(property.valueType(), path + "." + property.name()));
                if (!optional) object.require(property.name());
            }
            object.getExtra().put("additionalProperties", false);
            enclosingTypes.remove(type);
            return object;
        }

        private static Function<Object, Object> conversionOf(Type type) {
            if (type instanceof ParameterizedType generic && generic.getRawType() == List.class) {
                Function<Object, Object> element = conversionOf(generic.getActualTypeArguments()[0]);
                return value -> value == null ? null : ((List<?>) value).stream().map(element).toList();
            }
            Function<Object, Object> conversion = scalarConversionOf(type);
            return value -> value == null ? null : conversion.apply(value);
        }

        private static Function<Object, Object> scalarConversionOf(Type type) {
            if (type == int.class || type == Integer.class) return value -> Math.toIntExact(((Number) value).longValue());
            if (type == long.class || type == Long.class) return value -> ((Number) value).longValue();
            if (type == double.class || type == Double.class) return value -> ((Number) value).doubleValue();
            if (type instanceof Class<?> enumType && enumType.isEnum()) return value -> enumConstant(enumType, value);
            if (type instanceof Class<?> objectType && isObject(objectType)) return value -> instance(objectType, value);
            return value -> value;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static Object enumConstant(Class<?> enumType, Object value) {
            return Enum.valueOf((Class<? extends Enum>) enumType, String.valueOf(value));
        }

        private static Object instance(Class<?> type, Object value) {
            Map<?, ?> fields = (Map<?, ?>) value;
            List<Property> properties = properties(type);
            List<Object> values = new ArrayList<>();
            for (Property property : properties) {
                Object converted = conversionOf(property.valueType()).apply(fields.get(property.name()));
                values.add(property.isOptional() ? Optional.ofNullable(converted) : converted);
            }
            try {
                return type.isRecord() ? newRecord(type, values) : newObject(type, properties, values);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Cannot make a " + type.getName() + " from " + value, e);
            }
        }

        private static Object newRecord(Class<?> type, List<Object> values) throws ReflectiveOperationException {
            Class<?>[] componentTypes = Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType)
                    .toArray(Class<?>[]::new);
            Constructor<?> canonical = type.getDeclaredConstructor(componentTypes);
            canonical.setAccessible(true);
            try {
                return canonical.newInstance(values.toArray());
            } catch (InvocationTargetException e) {
                // The record's own check refused the value: that is what the caller has to hear.
                if (e.getCause() instanceof RuntimeException refused) throw refused;
                throw e;
            }
        }

        private static Object newObject(Class<?> type, List<Property> properties, List<Object> values)
                throws ReflectiveOperationException {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();
            for (int i = 0; i < properties.size(); i++) {
                Field field = (Field) properties.get(i).member();
                field.setAccessible(true);
                field.set(instance, values.get(i));
            }
            return instance;
        }

        private static boolean isObject(Class<?> type) {
            if (type.isRecord()) return true;
            if (type.isPrimitive() || type.isArray() || type.isInterface() || type.isEnum()
                    || Modifier.isAbstract(type.getModifiers()) || type.getName().startsWith("java.")) {
                return false;
            }
            return Arrays.stream(type.getDeclaredConstructors()).anyMatch(c -> c.getParameterCount() == 0);
        }

        private static List<Property> properties(Class<?> type) {
            if (type.isRecord()) {
                return Arrays.stream(type.getRecordComponents())
                        .map(component -> new Property(component.getName(), component.getGenericType(), component))
                        .toList();
            }
            Map<String, Property> fields = new LinkedHashMap<>();
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers())
                        && !field.isSynthetic()) {
                    fields.put(field.getName(), new Property(field.getName(), field.getGenericType(), field));
                }
            }
            return List.copyOf(fields.values());
        }
    }

    /** A record component or a field, by its name and declared type. */
    private record Property(String name, Type declaredType, Object member) {

        boolean isOptional() {
            return declaredType instanceof ParameterizedType generic && generic.getRawType() == Optional.class;
        }

        /** The type of its value: the declared one, or what the {@code Optional} holds. */
        Type valueType() {
            return isOptional() ? ((ParameterizedType) declaredType).getActualTypeArguments()[0] : declaredType;
        }
    }
}
