package ai.mindconnect.pathaccessor;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A {@link PathAccessor} that traverses JavaBean property hierarchies using
 * standard getter conventions ({@code getXxx()} / {@code isXxx()} for booleans).
 *
 * <p>Handles mixed trees: if an intermediate value turns out to be a {@link Map},
 * the remaining path segments are resolved via map key lookup instead of reflection.
 *
 * <p>Supports indexed access on {@link java.util.List} and array values:
 * {@code ${customer.orders[1].total}} reads {@code total} from the second element
 * of the {@code orders} list returned by {@code customer.getOrders()}.
 *
 * <p>A path names data, not code, and comes from a template someone else may write: only a
 * public instance method that answers something is read, never one {@link Object} declares
 * ({@code class}, {@code hashCode}, {@code toString}, {@code wait} …). A segment no such method
 * answers reads as {@code null}, like an unknown property.
 */
public class BeanPathAccessor implements PathAccessor {

    @Override
    public boolean supports(Object root) {
        if (root == null) return false;
        Class<?> cls = root.getClass();
        return !cls.isPrimitive()
                && !(root instanceof Map)
                && !(root instanceof String)
                && !(root instanceof Number)
                && !(root instanceof Boolean)
                && !cls.isRecord();
    }

    @Override
    public Object read(Object root, String path) {
        return PathSegment.walk(root, path, this::readProperty);
    }

    private Object readProperty(Object target, String name) {
        Class<?> cls = target.getClass();

        Method getter = findMethod(cls, getterName("get", name));
        if (getter != null) return invoke(getter, target);

        getter = findMethod(cls, getterName("is", name));
        if (getter != null) return invoke(getter, target);

        // Fallback: exact method name (covers record-like accessor style)
        getter = findMethod(cls, name);
        if (getter != null) return invoke(getter, target);

        return null;
    }

    private static String getterName(String prefix, String property) {
        if (property.isEmpty()) return prefix;
        return prefix + Character.toUpperCase(property.charAt(0)) + property.substring(1);
    }

    private static Method findMethod(Class<?> cls, String name) {
        Method method;
        try {
            method = cls.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
        if (declaredByObject(name) || method.getReturnType() == void.class
                || Modifier.isStatic(method.getModifiers())) {
            return null;
        }
        Method declared = publicDeclaration(cls, name);
        if (declared != null) return declared;
        // A public method of a class that is not public and implements it for no public type — a
        // local or nested class of the application. Never succeeds for a package a module keeps closed.
        return method.trySetAccessible() ? method : null;
    }

    private static boolean declaredByObject(String name) {
        try {
            Object.class.getMethod(name);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * The method as a public type declares it: a public method of a class that is not public — the
     * lists {@code List.of} makes — is called through the interface or superclass that is; empty
     * when no public type declares it.
     */
    private static Method publicDeclaration(Class<?> cls, String name) {
        List<Class<?>> types = new ArrayList<>();
        for (Class<?> type = cls; type != null; type = type.getSuperclass()) {
            types.add(type);
        }
        for (int i = 0; i < types.size(); i++) {
            Class<?> type = types.get(i);
            if (Modifier.isPublic(type.getModifiers()) && type.getModule().isExported(type.getPackageName())) {
                try {
                    return type.getMethod(name);
                } catch (NoSuchMethodException e) {
                    // This public type does not have it; a supertype or interface below may.
                }
            }
            for (Class<?> implemented : type.getInterfaces()) {
                if (!types.contains(implemented)) types.add(implemented);
            }
        }
        return null;
    }

    private static Object invoke(Method method, Object target) {
        try {
            return method.invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(
                    "Failed to read property via " + method.getName() + ": " + e.getMessage(), e);
        }
    }
}
