package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/**
 * A tool that wraps another answers what the wrapped one says of itself: whether it changes things
 * ({@code Tool.needsApproval()}) decides whether a call asks, and a wrapper that kept the default would
 * let a changing tool run unasked. A wrapper is a tool that holds a tool — a field, or a captured one
 * of an anonymous class.
 */
@AnalyzeClasses(locations = AreaLocations.class, importOptions = DoNotIncludeDemos.class)
class ToolWrapperTest {

    private static final String TOOL = "ai.mindconnect.agent.loop.port.out.Tool";

    private static final DescribedPredicate<JavaClass> WRAPS_A_TOOL =
            DescribedPredicate.describe("hold a tool", type -> !type.isInterface()
                    && !type.getModifiers().contains(JavaModifier.ABSTRACT)
                    && type.isAssignableTo(TOOL)
                    && type.getAllFields().stream().anyMatch(field -> field.getRawType().isAssignableTo(TOOL)));

    @ArchTest
    static final ArchRule wrappersForwardNeedsApproval = classes().that(WRAPS_A_TOOL)
            .should(new ArchCondition<>("declare needsApproval(), answering what the wrapped tool says") {
                @Override
                public void check(JavaClass wrapper, ConditionEvents events) {
                    boolean declares = wrapper.getMethods().stream()
                            .anyMatch(method -> method.getName().equals("needsApproval")
                                    && method.getRawParameterTypes().isEmpty());
                    events.add(new SimpleConditionEvent(wrapper, declares, wrapper.getName()
                            + (declares ? " declares" : " does not declare") + " needsApproval()"));
                }
            });
}
