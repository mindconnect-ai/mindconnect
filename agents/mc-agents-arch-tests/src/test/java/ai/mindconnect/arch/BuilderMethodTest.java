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
 * is offered by the directory, the management and the loop builder too, unless it is one of the few each
 * builder's class comment says it leaves out on purpose; and a method one of them has that the session
 * builder lacks is one of the few listed here with the reason, so a builder cannot grow a method of its
 * own unseen. Read from the class files, since a builder's signatures name classes of optional modules
 * that are not on this class path.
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
    void the_directory_builder_offers_every_method_of_the_session_builder_but_the_ones_it_leaves_out() {
        assertEquals(Set.of(), missing(LOCAL, Set.of(
                "mcpServer(McpServer[])", "builtInTools(BuiltInTools)", "approvalMemory(ApprovalMemory)",
                "skillResolver(SkillResolver)", "agentResolver(AgentResolver)", "registry(PluginRegistry)",
                // For a builder that builds on the session builder: this one installs nothing of its own first.
                "registryWithSettings()", "runtimePlugin(Plugin[])",
                // The home holds the data directory, and the sessions are kept on files there.
                "dataDirectory(Path)")));
    }

    @Test
    void the_management_builder_offers_every_method_of_the_session_builder_but_the_ones_it_leaves_out() {
        assertEquals(Set.of(), missing(MANAGEMENT, Set.of(
                "toolResolver(ToolResolver)", "toolResolver(SessionToolResolver[])",
                "builtInTools(BuiltInTools)", "mcpServer(McpServer[])", "skillDirectory(Path)",
                "skillResolver(SkillResolver)", "agentDirectory(Path)", "agentResolver(AgentResolver)",
                // It builds on the session builder's registry itself.
                "registryWithSettings()", "runtimePlugin(Plugin[])")));
    }

    @Test
    void the_loop_builder_offers_every_method_of_the_session_builder_but_the_ones_of_sessions() {
        assertEquals(Set.of(), missing(LOOP, Set.of(
                "toolResolver(SessionToolResolver[])", "inputGuard(InputGuard)", "outputGuard(OutputGuard)",
                "approvalMemory(ApprovalMemory)", "plugin(Plugin[])", "without(Class)", "registry(PluginRegistry)",
                // A bare loop has no plugins to start: it is built ready.
                "install()",
                // A typed setting moves what plugins keep, and a bare loop has no plugins.
                "dataDirectory(Path)", "setting(Object)", "setting(String, Object)",
                "settingSource(SettingSource)", "registryWithSettings()", "runtimePlugin(Plugin[])",
                "preferPlugin(String, String)")));
    }

    @Test
    void the_directory_builder_has_no_method_the_session_builder_lacks_but_its_home() {
        assertEquals(Set.of(), ownMethods(LOCAL, Set.of(
                // The one directory everything is read from: what the builder is for.
                "home(Path)")));
    }

    @Test
    void the_management_builder_has_no_method_the_session_builder_lacks_but_those_of_management() {
        assertEquals(Set.of(), ownMethods(MANAGEMENT, Set.of(
                // The files around a session, read by the management's own plugins; the session builder
                // has skillDirectory and agentDirectory for a directory of its own.
                "home(Path)", "userHomes()", "instructionFiles(Path)", "skillFiles(Path)", "settingsFiles(Path)",
                "userAgents(Path)", "projectAgents()",
                // The namespace a call works in: there are namespaces only with management.
                "scope(ScopeSupplier)")));
    }

    @Test
    void the_loop_builder_has_no_method_the_session_builder_lacks_but_those_of_a_bare_loop() {
        assertEquals(Set.of(), ownMethods(LOOP, Set.of(
                // The agent a bare loop runs, and its instructions without an agent: a session names its agent.
                "turnAgent(AgentDefinition)", "instructions(String)")));
    }

    /**
     * The methods {@code builder} has that the session builder lacks beyond {@code explained}, and each of
     * {@code explained} the builder no longer has: a list that is out of date fails too.
     */
    private static Set<String> ownMethods(String builder, Set<String> explained) {
        Set<String> own = publicMethodsOf(builder);
        Set<String> unexplained = new TreeSet<>(own);
        unexplained.removeAll(publicMethodsOf(SESSION));
        unexplained.removeAll(explained);
        unexplained.remove("build()");
        explained.stream().filter(method -> !own.contains(method)).map(method -> "not in the builder: " + method)
                .forEach(unexplained::add);
        return unexplained;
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
