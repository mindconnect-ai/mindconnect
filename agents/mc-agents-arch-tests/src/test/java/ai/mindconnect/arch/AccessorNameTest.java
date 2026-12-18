package ai.mindconnect.arch;

import java.util.List;
import java.util.TreeSet;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaFieldAccess;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;

/**
 * A no-argument accessor of an inbound port that only hands out a field is named after the thing,
 * record style ({@code sessionId()}, {@code scope()}); {@code get…} is for a query that loads or
 * assembles something (doc/agent/conventions.md, Methods). Told from the class files: a {@code get…()}
 * of a {@code port.in} interface whose every implementation here reads one field and calls nothing.
 */
@AnalyzeClasses(locations = AreaLocations.class, importOptions = DoNotIncludeDemos.class)
class AccessorNameTest {

    @ArchTest
    static void a_port_in_accessor_that_returns_a_field_is_not_named_get(JavaClasses classes) {
        TreeSet<String> violations = new TreeSet<>();
        for (JavaClass port : classes) {
            if (!port.isInterface() || !port.getPackageName().contains(".port.in")) {
                continue;
            }
            for (JavaMethod method : port.getMethods()) {
                if (isGetter(method)) {
                    List<JavaMethod> implementations = implementationsOf(classes, port, method);
                    if (!implementations.isEmpty() && implementations.stream().allMatch(AccessorNameTest::returnsAField)) {
                        violations.add(port.getName() + "." + method.getName() + "()");
                    }
                }
            }
        }
        if (!violations.isEmpty()) {
            throw new AssertionError("Accessors that only hand out a field are named after the thing, without get: "
                    + violations);
        }
    }

    private static boolean isGetter(JavaMethod method) {
        return method.getRawParameterTypes().isEmpty() && method.getName().matches("get[A-Z].*")
                && !method.getModifiers().contains(JavaModifier.STATIC);
    }

    private static List<JavaMethod> implementationsOf(JavaClasses classes, JavaClass port, JavaMethod method) {
        return classes.stream()
                .filter(type -> !type.isInterface() && !type.getModifiers().contains(JavaModifier.ABSTRACT))
                .filter(type -> type.isAssignableTo(port.getName()))
                .flatMap(type -> type.tryGetMethod(method.getName()).stream())
                .toList();
    }

    /** The body reads one field and calls nothing: {@code return field;}. */
    private static boolean returnsAField(JavaMethod method) {
        List<JavaFieldAccess> reads = method.getFieldAccesses().stream()
                .filter(access -> access.getAccessType() == JavaFieldAccess.AccessType.GET).toList();
        return reads.size() == 1 && method.getFieldAccesses().size() == 1
                && method.getCallsFromSelf().isEmpty() && noOtherAccess(method);
    }

    private static boolean noOtherAccess(JavaMethod method) {
        return method.getAccessesFromSelf().stream().map(JavaAccess::getTarget)
                .allMatch(target -> target instanceof AccessTarget.FieldAccessTarget);
    }
}
