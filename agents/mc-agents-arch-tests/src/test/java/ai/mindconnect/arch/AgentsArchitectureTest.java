package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.EvaluationResult;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

import java.util.TreeSet;

/** The shared rules over every module the agents aggregator lists but the demos; see mc-arch-rules. */
@AnalyzeClasses(locations = AreaLocations.class, importOptions = DoNotIncludeDemos.class)
class AgentsArchitectureTest {

    static final String VECTOR_STORE = "agents/vectorstore";
    /** What the vector store may take from agents/: the shared primitives. */
    static final String SHARED = "agents/shared";
    static final String PLATFORM_SPRING = LevelDependencyTest.PLATFORM_SPRING + "/";

    @ArchTest
    static final ArchTests conventions = ArchTests.in(McArchRules.class);

    /** Not part of {@code conventions}: asserted here because this area holds no violation; see the rule. */
    @ArchTest
    static final ArchRule narrowMethods = McArchRules.narrowMethods;

    /**
     * The agents know no conversations: a session keeps its messages in a
     * repository of its own, and conversations are an area of their own that
     * a bridge will join to sessions — the one place that may know both.
     */
    @ArchTest
    static final ArchRule agentsKnowNoConversations = noClasses().that().resideInAPackage("ai.mindconnect.agent..")
            .should().dependOnClassesThat().resideInAPackage("ai.mindconnect.conversation..")
            .as("Sessions: the agents know no conversations");

    /**
     * The session level runs sessions; management administers and stores them and
     * builds on the session level. A session module that knew management would turn the
     * layers into a circle and pull stores and their formats into every
     * embedded program. Told apart by module directory, not by package: a
     * package name does not always say the level its module belongs to.
     */
    @ArchTest
    static final ArchRule sessionKnowsNoManagement = noClasses().that(inModuleDirectory("agents/session/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/management/"))
            .as("Levels: no session module depends on a management module");

    /**
     * Tools run inside a session; management administers sessions and builds on
     * the tools. A tool module that knew management would pull its stores into
     * every program that only wants the tool.
     */
    @ArchTest
    static final ArchRule toolsKnowNoManagement = noClasses().that(inModuleDirectory("agents/tools/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/management/"))
            .as("Levels: no tools module depends on a management module");

    /**
     * The loop turns one agent's turns; the session level runs sessions on it and
     * management administers them. A loop that knew either would drag sessions,
     * stores and their formats into whoever only wants to loop over a model.
     */
    @ArchTest
    static final ArchRule loopKnowsNoHigherLevel = noClasses().that(inModuleDirectory("agents/loop/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/session/").or(inModuleDirectory("agents/management/")))
            .as("Levels: no loop module depends on a session or management module");

    /**
     * The platform delivers the levels below it: protocol, REST, screens,
     * security, CLI, starters and apps. The product core (stored agents,
     * sessions, users, namespaces, credentials, extensions, the registry) is
     * management. A management, tools, session, loop or shared module that
     * knew the platform would make every embedded program carry it.
     */
    @ArchTest
    static final ArchRule managementKnowsNoPlatform = noClasses().that(inModuleDirectory("agents/management/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/platform/"))
            .as("Levels: no management module depends on a platform module");

    @ArchTest
    static final ArchRule sessionLoopAndSharedKnowNoPlatform = noClasses().that(inModuleDirectory("agents/session/")
                    .or(inModuleDirectory("agents/loop/")).or(inModuleDirectory("agents/shared/")))
            .should().dependOnClassesThat(inModuleDirectory("agents/platform/"))
            .as("Levels: no session, loop or shared module depends on a platform module");

    /**
     * A tool runs inside a session; the platform wires it into a server. A tool
     * module that knew the platform would carry a server into every program
     * that only wants the tool.
     */
    @ArchTest
    static final ArchRule toolsKnowNoPlatform = noClasses().that(inModuleDirectory("agents/tools/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/platform/"))
            .as("Levels: no tools module depends on a platform module");

    /**
     * Delivery modules work with the product core through its API modules;
     * only starters and apps wire the implementations. Held for the areas
     * where it is true today: credentials and extensions are still used
     * through implementation classes by mc-agent-admin-ui-rest (the OAuth flow,
     * the extension class path audit).
     */
    @ArchTest
    static final ArchRule deliveryKnowsNoNamespaceOrRegistryImplementation = noClasses()
            .that(inDeliveryModule())
            .should().dependOnClassesThat(inModuleDirectory("agents/management/mc-namespace/")
                    .or(inModuleDirectory("agents/management/mc-namespace-file/"))
                    .or(inModuleDirectory("agents/management/mc-namespace-pg/"))
                    .or(inModuleDirectory("agents/management/mc-agent-registry/"))
                    .or(inModuleDirectory("agents/management/mc-agent-registry-github/"))
                    .or(inModuleDirectory("agents/management/mc-agent-registry-file/"))
                    .or(inModuleDirectory("agents/management/mc-agent-registry-initialdata/"))
                    .or(inModuleDirectory("agents/management/mc-agent-registry-pg/"))
                    .or(inModuleDirectory("agents/management/mc-agent-registry-workflow/")))
            .as("Levels: no delivery module depends on an implementation of the namespaces or the registry");

    /** The same for the users: the screens, the API and security see them through mc-user-api. */
    @ArchTest
    static final ArchRule deliveryKnowsNoUserImplementation = noClasses()
            .that(inDeliveryModule())
            .should().dependOnClassesThat(inModuleDirectory("agents/management/mc-user/")
                    .or(inModuleDirectory("agents/management/mc-user-file/"))
                    .or(inModuleDirectory("agents/management/mc-user-pg/")))
            .as("Levels: no delivery module depends on an implementation of the users");

    /**
     * Spring lives in one folder: no class compiled in a module under agents/
     * outside agents/platform/spring uses Spring, so that an embedded program
     * never carries it. The bytecode half of the POM rule in
     * {@link LevelDependencyTest}; its exceptions add the modules that reach
     * Spring through a library without declaring it. The demos are left out
     * ({@link DoNotIncludeDemos}).
     */
    @ArchTest
    static final ArchRule springOnlyInPlatformSpring = noClasses()
            .that(inModuleDirectory("agents/").and(DescribedPredicate.not(inModuleDirectory(PLATFORM_SPRING))))
                    .and(DescribedPredicate.not(inSpringException()))
            .should().dependOnClassesThat().resideInAPackage("org.springframework..")
            .as("Levels: no module under agents/ outside agents/platform/spring depends on Spring");

    /**
     * The admin UI's services do the screens' work and answer them as endpoints; its routes, written by the
     * endpoint processor with the bindings beside the services, name their paths, and the Spring controllers that
     * remain only delegate. Knowing no Spring and no servlet, they serve the same screens from another web
     * framework.
     */
    @ArchTest
    static final ArchRule adminUiServicesKnowNoWebFramework = noClasses()
            .that().resideInAnyPackage("ai.mindconnect.agent.admin.ui.shell..",
                    "ai.mindconnect.agent.admin.ui.common..",
                    "ai.mindconnect.agent.admin.ui.agent..",
                    "ai.mindconnect.agent.admin.ui.skill..",
                    "ai.mindconnect.agent.admin.ui.llm..",
                    "ai.mindconnect.agent.admin.ui.tool..",
                    "ai.mindconnect.agent.admin.ui.vectorstore..",
                    "ai.mindconnect.agent.admin.ui.session..",
                    "ai.mindconnect.agent.admin.ui.namespace..",
                    "ai.mindconnect.agent.admin.ui.profile..",
                    "ai.mindconnect.agent.admin.ui.extension..",
                    "ai.mindconnect.agent.admin.ui.migration..",
                    "ai.mindconnect.agent.admin.ui.route..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.servlet..")
            .as("Levels: the admin UI's services and routes know neither Spring nor servlets");

    /** The chat UI's services, pages, components, streams and routes, as the admin UI's. */
    @ArchTest
    static final ArchRule chatUiServicesKnowNoWebFramework = noClasses()
            .that().resideInAPackage("ai.mindconnect.agent.chat.ui..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.servlet..")
            .as("Levels: the chat UI's services and routes know neither Spring nor servlets");

    /**
     * The admin UI's screens open chats by the chat's routes in mc-agent-ui-shared, and know nothing else of the
     * chat UI: either UI can be left out of an application.
     */
    @ArchTest
    static final ArchRule adminUiServicesKnowNoChatUi = noClasses()
            .that(inModuleDirectory("agents/platform/mc-agent-admin-ui-service/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/platform/mc-agent-chat-ui-service/"))
            .as("Levels: the admin UI's services know nothing of the chat UI's");

    /**
     * The platform modules outside agents/platform/spring are the delivery without a web framework: what the
     * screens and the API do, served by the Spring modules and, later, by another framework. They know neither
     * Spring nor servlets, nor a class of a Spring module — that would bring Spring back through the side door.
     */
    @ArchTest
    static final ArchRule neutralPlatformKnowsNoSpringPlatform = noClasses()
            .that(inModuleDirectory("agents/platform/").and(DescribedPredicate.not(inModuleDirectory(PLATFORM_SPRING))))
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.servlet..")
            .orShould().dependOnClassesThat(inModuleDirectory(PLATFORM_SPRING))
            .as("Levels: no platform module outside agents/platform/spring depends on Spring, servlets or a module"
                    + " of agents/platform/spring");

    /**
     * Quarkus, the Vert.x router it serves HTTP with and the CDI annotations its beans carry are used in
     * agents/platform/quarkus and nowhere else under agents/: what a Quarkus module wires is plain Java that
     * the Spring modules wire too.
     */
    @ArchTest
    static final ArchRule quarkusLivesInPlatformQuarkus = noClasses()
            .that(DescribedPredicate.not(inModuleDirectory(LevelDependencyTest.PLATFORM_QUARKUS + "/")))
            .should().dependOnClassesThat().resideInAnyPackage("io.quarkus..", "io.vertx..", "jakarta.enterprise..")
            .as("Levels: no module outside agents/platform/quarkus depends on Quarkus, Vert.x or CDI");

    /** The exception list only shrinks: a listed module that no longer uses Spring must leave it. */
    @ArchTest
    static void springExceptionsStillUseSpring(JavaClasses classes) {
        for (String module : new TreeSet<>(LevelDependencyTest.SPRING_USED_OUTSIDE_PLATFORM_SPRING.keySet())) {
            EvaluationResult result = noClasses().that(McModule.inModuleWhere("in " + module, module::equals))
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..")
                    .allowEmptyShould(true).evaluate(classes);
            if (!result.hasViolation()) {
                throw new AssertionError(module + " is listed as a Spring exception but uses no Spring any more"
                        + " (or has no classes here) — remove it from LevelDependencyTest.SPRING_USED_OUTSIDE_PLATFORM_SPRING");
            }
        }
    }

    private static DescribedPredicate<JavaClass> inSpringException() {
        return McModule.inModuleWhere("in a listed Spring exception",
                LevelDependencyTest.SPRING_USED_OUTSIDE_PLATFORM_SPRING::containsKey);
    }

    /**
     * The platform modules that are neither a starter nor an app, told by artifact id as in
     * {@link LevelDependencyTest#isStarterOrApp}.
     */
    private static DescribedPredicate<JavaClass> inDeliveryModule() {
        return inModuleDirectory("agents/platform/").and(McModule.inModuleWhere("neither a starter nor an app",
                artifactId -> !LevelDependencyTest.isStarterOrApp(artifactId)));
    }

    /**
     * The vector store is a side area that lies under agents/ for now: a
     * program takes it for its embeddings without the agent runtime, so it
     * takes from agents/ only the shared primitives and ports, never a service
     * or an adapter.
     */
    @ArchTest
    static final ArchRule vectorStoreKnowsNoAgents = noClasses().that(inModuleDirectory(VECTOR_STORE + "/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/")
                    .and(DescribedPredicate.not(inModuleDirectory(VECTOR_STORE + "/")))
                    .and(DescribedPredicate.not(inModuleDirectory(SHARED + "/")))
                    .and(McModule.inModuleWhere("are not in an -api module", artifactId -> !artifactId.endsWith("-api"))))
            .as("Side areas: the vector store takes from agents/ only the shared modules and the -api modules");

    private static DescribedPredicate<JavaClass> inModuleDirectory(String directory) {
        return DescribedPredicate.describe("are compiled in a module under " + directory,
                javaClass -> javaClass.getSource()
                        .map(source -> source.getUri().toString().contains("/" + directory))
                        .orElse(false));
    }
}
