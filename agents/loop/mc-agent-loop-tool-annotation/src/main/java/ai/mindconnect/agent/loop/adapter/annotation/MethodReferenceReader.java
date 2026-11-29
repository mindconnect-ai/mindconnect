package ai.mindconnect.agent.loop.adapter.annotation;

import java.io.Serializable;
import java.lang.invoke.MethodHandleInfo;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Optional;

/**
 * Reads which method a method reference such as {@code clock::currentTime} refers to, and on which
 * object. A serializable lambda carries a {@link SerializedLambda} that names the implementation class,
 * method and descriptor and holds the bound receiver; this is the one way the JDK tells a method
 * reference's target without calling it. Everything that is not a bound or static reference to a
 * method fails here, when the tool is made.
 */
final class MethodReferenceReader {

    private MethodReferenceReader() {
    }

    /** @throws IllegalArgumentException for anything but a bound or static method reference */
    static MethodTool toolOf(Serializable reference) {
        SerializedLambda lambda = serializedLambdaOf(reference);
        String passed = simpleName(lambda.getImplClass()) + "::" + lambda.getImplMethodName();
        if (lambda.getImplMethodName().startsWith("lambda$")) {
            throw new IllegalArgumentException("MethodTool.of was given a lambda (in "
                    + simpleName(lambda.getCapturingClass()) + "); it takes a method reference to a method with "
                    + "@ToolMethod, such as clock::currentTime. A method reference the compiler has to wrap — to "
                    + "super, to a varargs method or to a protected method of another package — is a lambda too");
        }
        if (lambda.getImplMethodKind() == MethodHandleInfo.REF_newInvokeSpecial) {
            throw new IllegalArgumentException("MethodTool.of was given " + passed + ", a constructor and no "
                    + "reference to a method; it takes one such as clock::currentTime");
        }
        Class<?> owner = classOf(lambda.getImplClass(), reference);
        Method method = methodOf(owner, lambda.getImplMethodName(), lambda.getImplMethodSignature())
                .orElseThrow(() -> new IllegalArgumentException("MethodTool.of was given " + passed
                        + ", a method that " + owner.getSimpleName() + " does not declare or inherit"));
        if (lambda.getImplMethodKind() == MethodHandleInfo.REF_invokeStatic) {
            return new MethodTool(null, method);
        }
        if (lambda.getCapturedArgCount() == 0) {
            throw new IllegalArgumentException("MethodTool.of was given " + passed + ", a reference that takes the "
                    + "object as its first argument; it takes a reference bound to the object the tool calls, such "
                    + "as clock::" + lambda.getImplMethodName());
        }
        return new MethodTool(lambda.getCapturedArg(0), method);
    }

    private static SerializedLambda serializedLambdaOf(Serializable reference) {
        try {
            Method writeReplace = reference.getClass().getDeclaredMethod("writeReplace");
            writeReplace.setAccessible(true);
            if (writeReplace.invoke(reference) instanceof SerializedLambda lambda) return lambda;
        } catch (NoSuchMethodException e) {
            // Not a lambda at all, such as an object of a class of its own: refused below.
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalArgumentException("MethodTool.of cannot read the method reference it was given", e);
        }
        throw new IllegalArgumentException("MethodTool.of was given an object of " + reference.getClass().getName()
                + "; it takes a method reference to a method with @ToolMethod, such as clock::currentTime");
    }

    private static Class<?> classOf(String internalName, Serializable reference) {
        try {
            return Class.forName(internalName.replace('/', '.'), false, reference.getClass().getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("MethodTool.of cannot load " + internalName
                    + ", the class of the method reference it was given", e);
        }
    }

    /**
     * The method {@code owner} declares or inherits under {@code name} and {@code descriptor}. The
     * compiler names the class of the reference's receiver as the owner, which for an inherited method
     * is a subclass of the one that declares it.
     */
    private static Optional<Method> methodOf(Class<?> owner, String name, String descriptor) {
        Deque<Class<?>> open = new ArrayDeque<>();
        open.add(owner);
        while (!open.isEmpty()) {
            Class<?> type = open.poll();
            Optional<Method> declared = Arrays.stream(type.getDeclaredMethods())
                    .filter(each -> each.getName().equals(name) && descriptorOf(each).equals(descriptor))
                    .findFirst();
            if (declared.isPresent()) return declared;
            if (type.getSuperclass() != null) open.add(type.getSuperclass());
            open.addAll(Arrays.asList(type.getInterfaces()));
        }
        return Optional.empty();
    }

    private static String descriptorOf(Method method) {
        StringBuilder descriptor = new StringBuilder("(");
        for (Class<?> parameter : method.getParameterTypes()) descriptor.append(parameter.descriptorString());
        return descriptor.append(')').append(method.getReturnType().descriptorString()).toString();
    }

    private static String simpleName(String internalName) {
        return internalName.substring(Math.max(internalName.lastIndexOf('/'), internalName.lastIndexOf('$')) + 1);
    }
}
