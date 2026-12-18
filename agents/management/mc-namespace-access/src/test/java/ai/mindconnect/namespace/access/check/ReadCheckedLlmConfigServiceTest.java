package ai.mindconnect.namespace.access.check;

import ai.mindconnect.common.NotFoundException;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.scope.TenantScope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The LLM configs as a host hands them to its doors, over the store the access plugin decorates: a config is
 * saved and deleted where it may be managed, renamed where both names may; one that may not be read is not
 * there: not listed, not found, not resolved, none to change; a rename or a delete is told to the follower after
 * the write.
 */
class ReadCheckedLlmConfigServiceTest {

    private final LlmConfigRepository raw = new InMemoryLlmConfigRepository(TenantScope.local());
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(TenantScope.local());
    private final LlmConfigService stored = new DefaultLlmConfigService(raw, prices);
    private final RecordingAccessGuard follower = new RecordingAccessGuard();

    @Test
    void a_new_config_is_no_rename_a_changed_name_is_and_a_delete_is_told() {
        LlmConfigService configs = checked(Set.of("opus", "opus-5"), Set.of());
        LlmConfig saved = configs.save(config("opus"));
        LlmConfig changed = configs.save(saved.withApiKey("other"));
        LlmConfig renamed = configs.save(changed.withName("opus-5"));

        assertThat(configs.delete(renamed.id())).isTrue();
        assertThat(configs.delete(LlmConfigId.of("gone"))).isFalse();

        assertThat(follower.told).containsExactly(
                "renamed LlmConfig[name=opus] to LlmConfig[name=opus-5]",
                "deleted LlmConfig[name=opus-5]");
    }

    @Test
    void saving_and_deleting_need_managing_the_config() {
        LlmConfig payroll = stored.save(config("payroll"));
        LlmConfigService configs = checked(Set.of(), Set.of());

        assertThatThrownBy(() -> configs.save(config("opus"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> configs.save(payroll.withApiKey("other"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> configs.delete(payroll.id())).isInstanceOf(AccessDeniedException.class);
        assertThat(stored.getConfigs()).extracting(LlmConfig::name).containsExactly("payroll");
        assertThat(follower.told).isEmpty();
    }

    @Test
    void a_rename_needs_managing_the_stored_and_the_new_name() {
        LlmConfig payroll = stored.save(config("payroll"));
        LlmConfig mine = stored.save(config("mine"));
        LlmConfigService configs = checked(Set.of("mine", "mine-x"), Set.of());

        assertThatThrownBy(() -> configs.save(payroll.withName("mine-x")))
                .as("one it may not manage under its stored name").isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> configs.save(mine.withName("payroll")))
                .as("onto a name it may not manage").isInstanceOf(AccessDeniedException.class);
        assertThat(stored.getConfigs()).extracting(LlmConfig::name).containsExactlyInAnyOrder("payroll", "mine");
        assertThat(follower.told).isEmpty();
    }

    @Test
    void a_config_one_may_not_read_is_none_to_change_or_delete() {
        LlmConfig secret = stored.save(config("secret"));
        LlmConfigService configs = checked(Set.of("secret"), Set.of("secret"));

        assertThatThrownBy(() -> configs.save(secret.withApiKey("other")))
                .isInstanceOf(NotFoundException.class).hasMessage("LLM config not found: " + secret.id().value());
        assertThat(configs.delete(secret.id())).isFalse();
        assertThat(stored.findConfig(secret.id())).isPresent();
        assertThat(follower.told).isEmpty();
    }

    @Test
    void a_config_one_may_not_read_is_neither_listed_nor_found_nor_resolved() {
        LlmConfig secret = stored.save(config("secret"));
        stored.save(config("open"));
        stored.save(LlmConfig.alias("hidden-alias", "secret"));
        LlmConfigService configs = checked(Set.of(), Set.of("secret"));

        assertThat(configs.getConfigs()).extracting(LlmConfig::name).containsExactlyInAnyOrder("open", "hidden-alias");
        assertThat(configs.findConfig(secret.id())).isEmpty();
        assertThat(configs.findConfig("secret")).isEmpty();
        assertThat(configs.findResolvedConfig("secret")).isEmpty();
        assertThat(configs.findResolvedConfig("open")).isPresent();
        assertThat(configs.findResolvedConfig("hidden-alias"))
                .as("an alias one may read resolves to no config one may not").isEmpty();
        stored.save(LlmConfig.alias("open-alias", "open"));
        assertThat(configs.findResolvedConfig("open-alias")).get().extracting(LlmConfig::name).isEqualTo("open");
    }

    /** The door over a service on the store as the access plugin decorates it, both asking the same guard. */
    private LlmConfigService checked(Set<String> managed, Set<String> hidden) {
        NameAccessGuard guard = new NameAccessGuard(managed, hidden);
        LlmConfigService onCheckedStore = new DefaultLlmConfigService(
                new AccessCheckedLlmConfigRepository(raw, guard, follower), prices);
        return new ReadCheckedLlmConfigService(onCheckedStore, () -> Optional.of(guard));
    }

    private static LlmConfig config(String name) {
        return LlmConfig.of(name, StandardLlmModelProvider.ANTHROPIC, "claude-opus-5").withApiKey("key");
    }
}
