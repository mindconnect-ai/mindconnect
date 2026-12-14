package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.api.service.skill.SkillApiService;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.management.skill.DefaultSkillEditingService;
import ai.mindconnect.agent.management.skill.SkillEditingService;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.common.DomainException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A skill is looked up by name, so the API refuses a name no model could type
 * as the caller's mistake and a name another skill already has as a conflict —
 * instead of failing with 500, or storing a second skill nobody can reach.
 * The caller's own SKILL.md files are listed and read beside the stored skills,
 * and refused to every change.
 */
class SkillApiControllerTest {

    private static final UserId DEV = UserId.of("dev");

    @TempDir
    Path dir;

    private final InMemorySkillRepository repository = new InMemorySkillRepository(ScopeSupplier.local());
    private final SkillApiController controller = new SkillApiController(new SkillApiService(
            RegistryRuntime.over(skillEditing()), AgentApiControllerAgentTest.JSON));

    private PluginRegistry skillEditing() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(UserSkillDirectory.class, () -> UserSkillDirectory.of(dir.resolve("{user}").toString()));
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(Scope.of(Namespace.DEFAULT, DEV)));
        registry.provide(SkillRepository.class, () -> repository);
        registry.provide(SkillEditingService.class, () -> new DefaultSkillEditingService(registry));
        return registry;
    }

    private static JsonNode request(String name) {
        Map<String, Object> skill = new java.util.HashMap<>(Map.of("description", "Use when releasing",
                "instructions", "Tag, then push."));
        skill.put("name", name);
        return AgentApiControllerAgentTest.JSON.valueToTree(skill);
    }

    private static JsonNode json(String json) {
        try {
            return AgentApiControllerAgentTest.JSON.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private MockMvc mvc() {
        return MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(new StringHttpMessageConverter(),
                        new MappingJackson2HttpMessageConverter(AgentApiControllerAgentTest.JSON))
                .setCustomArgumentResolvers(new CurrentUserWebConfig.Resolver(
                        new CurrentCaller(Optional.empty(), false, DEV.value())))
                .setControllerAdvice(new ApiErrorAdvice()).build();
    }

    @Test
    void anUnusableNameIsABadRequest() {
        assertRefused(() -> controller.create(request("Weekly Report")), "INVALID");
        assertRefused(() -> controller.create(request(null)), "INVALID");
        assertThat(repository.findAll()).isEmpty();
    }

    @Test
    void aNameAnotherSkillHasIsAConflict_onCreateAndOnRename() {
        controller.create(request("release"));
        assertRefused(() -> controller.create(request("Release")), "NAME_TAKEN");

        Skill other = controller.create(request("hotfix"));
        assertRefused(() -> controller.update(other.id().value(), json("{\"name\":\"release\"}")), "NAME_TAKEN");
        assertThat(repository.findAll()).extracting(Skill::name).containsExactly("hotfix", "release");
    }

    private static void assertRefused(ThrowingCallable save, String code) {
        assertThatThrownBy(save).isInstanceOfSatisfying(DomainException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }

    @Test
    void savingASkillUnderItsOwnNameIsNoConflict() {
        Skill saved = controller.create(request("release"));

        var updated = controller.update(saved.id().value(),
                json("{\"description\":\"Use when cutting a release\"}"));

        assertThat(updated.description()).isEqualTo("Use when cutting a release");
    }

    @Test
    void aRefusalAnswersWithTheBodyOfEveryRefusal() throws Exception {
        controller.create(request("release"));
        var mvc = mvc();

        mvc.perform(post("/api/skills")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"release\",\"description\":\"d\",\"instructions\":\"i\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NAME_TAKEN"));
        mvc.perform(get("/api/skills/" + ai.mindconnect.agent.EntityId.randomValue()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void aSkillIsCreatedInItsGroup_andEmptyInstructionsAreABadRequest() throws Exception {
        var mvc = mvc();

        mvc.perform(post("/api/skills").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"release\",\"group\":\"Ops\",\"instructions\":\"Tag, then push.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.group").value("ops"))
                .andExpect(jsonPath("$.enabled").value(true));
        mvc.perform(post("/api/skills").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"empty\",\"instructions\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
        Skill release = repository.findByName("release").orElseThrow();
        mvc.perform(patch("/api/skills/" + release.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"group\":null,\"tools\":[\"bash\"],\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.group").value(Skill.GENERAL))
                .andExpect(jsonPath("$.tools[0]").value("bash"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.instructions").value("Tag, then push."));
        mvc.perform(patch("/api/skills/" + release.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instructions\":null}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/skills/" + release.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutions\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Skill has no field 'instrutions'"));
    }

    @Test
    void whatTheStoreOwnsOfASkillIsIgnored() throws Exception {
        var mvc = mvc();

        mvc.perform(post("/api/skills").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"mine\",\"source\":\"USER\",\"directory\":\"/etc\",\"version\":7,"
                                + "\"name\":\"release\",\"instructions\":\"Tag.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.not("mine")))
                .andExpect(jsonPath("$.source").value("MANAGED"))
                .andExpect(jsonPath("$.directory").doesNotExist());
        Skill release = repository.findByName("release").orElseThrow();
        mvc.perform(patch("/api/skills/" + release.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"other\",\"source\":\"USER\",\"createdAt\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(release.id().value()))
                .andExpect(jsonPath("$.source").value("MANAGED"));
        assertThat(repository.findById(release.id()).orElseThrow().createdAt()).isEqualTo(release.createdAt());
    }

    @Test
    void aStaleVersionIsAConflict() throws Exception {
        Skill release = controller.create(request("release"));
        controller.update(release.id().value(), json("{\"description\":\"Changed.\"}"));

        mvc().perform(patch("/api/skills/" + release.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + release.version() + ",\"description\":\"Stale.\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"))
                .andExpect(jsonPath("$.expectedVersion").value(release.version()))
                .andExpect(jsonPath("$.storedVersion").value(release.version() + 1));
    }

    @Test
    void theCallersOwnFileIsListedAndRead_andChangingItIsAConflict() throws Exception {
        Path devs = Files.createDirectories(dir.resolve("dev"));
        Files.writeString(devs.resolve("notes.md"), "---\ndescription: Use when taking notes\n---\nWrite them down.");
        controller.create(request("release"));
        var mvc = mvc();

        mvc.perform(get("/api/skills"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("release"))
                .andExpect(jsonPath("$[1].name").value("notes"))
                .andExpect(jsonPath("$[1].source").value("USER"));
        mvc.perform(get("/api/skills/notes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.instructions").value("Write them down."));
        mvc.perform(patch("/api/skills/notes").contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"x\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("READ_ONLY"));
        mvc.perform(delete("/api/skills/notes"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("READ_ONLY"));
    }

    @Test
    void aSkillComesAsMarkdown_andAMissingOneIsTheJsonOfEveryRefusal() throws Exception {
        Skill release = controller.create(request("release"));
        var mvc = mvc();

        mvc.perform(get("/api/skills/" + release.id().value() + "/markdown"))
                .andExpect(status().isOk())
                .andExpect(content().string(release.toMarkdown()));
        mvc.perform(get("/api/skills/nobody/markdown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
