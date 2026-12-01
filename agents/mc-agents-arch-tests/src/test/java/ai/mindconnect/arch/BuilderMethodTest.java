package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;

/**
 * Keeps the other builders from drifting away from {@code SessionRuntimeBuilder}: a method it gains
 * is offered by the local, the management and the loop builder too, unless it is one of the few each
 * builder's class comment says it leaves out on purpose. Read from the class files, since
 * a builder's signatures name classes of optional modules that are not on this class path.
 */
class BuilderMethodTest {

    private static final String SESSION = "ai.mindconnect.agent.session.builder.SessionRuntimeBuilder";
    private static final String LOCAL = "ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder";
    private static final String MANAGEMENT = "ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder";
    private static final String LOOP = "ai.mindconnect.agent.loop.builder.AgentLoopBuilder";

    private static final JavaClasses BUILDERS = new ClassFileImporter().importPaths(
            classes("agents/session/mc-agent-session-builder"), classes("agents/session/mc-agent-session-directory-builder"),
            classes("agents/management/mc-agent-management-builder"), classes("agents/loop/mc-agent-loop-builder"));

    @Test
    void the_local_builder_offers_every_method_of_the_session_builder_but_the_ones_it_leaves_out() {
        assertEquals(Set.of(), missing(LOCAL, Set.of(
                "mcpServer(McpServer[])", "tools(BuiltInTools)", "approvalMemory(ApprovalMemory)",
                "skillResolver(SkillResolver)", "agentResolver(AgentResolver)", "registry(PluginRegistry)")));
    }

    @Test
    void the_management_builder_offers_every_method_of_the_session_builder_but_the_ones_it_leaves_out() {
        assertEquals(Set.of(), missing(MANAGEMENT, Set.of(
                "toolResolver(ToolResolver)", "toolResolver(SessionToolResolver[])",
                "tools(BuiltInTools)", "mcpServer(McpServer[])", "skillDirectory(Path)",
                "skillResolver(SkillResolver)", "agentDirectory(Path)", "agentResolver(AgentResolver)")));
    }

    @Test
    void the_loop_builder_offers_every_method_of_the_session_builder_but_the_ones_of_sessions() {
        assertEquals(Set.of(), missing(LOOP, Set.of(
                "toolResolver(SessionToolResolver[])", "inputGuard(InputGuard)", "outputGuard(OutputGuard)",
                "approvalMemory(ApprovalMemory)", "plugin(Plugin[])", "without(Class)", "registry(PluginRegistry)")));
    }

    /**
     * The session builder's methods {@code builder} lacks beyond {@code leftOut}, and each of
     * {@code leftOut} the session builder no longer has: a list that is out of date fails too.
     */
    private static Set<String> missing(String builder, Set<String> leftOut) {
        Set<String> session = publicMethodsOf(SESSION);
        Set<String> missing = new TreeSet<>(session);
        missing.removeAll(publicMethodsOf(builder));
        missing.removeAll(leftOut);
        leftOut.stream().filter(method -> !session.contains(method)).map(method -> "not in the session builder: " + method)
                .forEach(missing::add);
        return missing;
    }

    private static Set<String> publicMethodsOf(String builder) {
        return BUILDERS.get(builder).getMethods().stream()
                .filter(method -> method.getModifiers().contains(JavaModifier.PUBLIC))
                .map(BuilderMethodTest::signature)
                .collect(Collectors.toSet());
    }

    private static String signature(JavaMethod method) {
        List<JavaClass> parameter = method.getRawParameterTypes();
        return method.getName() + parameter.stream().map(JavaClass::getSimpleName)
                .collect(Collectors.joining(", ", "(", ")"));
    }

    private static Path classes(String module) {
        return RepositoryRoot.find().resolve(module).resolve("target/classes");
    }
}
