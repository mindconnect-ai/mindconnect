package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;

/**
 * The stored LLM prices as the registry hands them out, to its {@code LlmPriceService} and to everybody else: a
 * price is part of the config it prices, so saving and deleting one needs {@code MANAGE} on that config — on
 * both, where a save moves it to another — as {@link AccessCheckedLlmConfigRepository} asks, and is reported to the
 * audit as a change of the config. Reading is not checked: the costs of every session are reckoned with them.
 */
public final class AccessCheckedLlmPriceRepository implements LlmPriceRepository {

    private final LlmPriceRepository llmPriceRepository;
    private final DefinitionWrite write;

    public AccessCheckedLlmPriceRepository(LlmPriceRepository llmPriceRepository, AccessGuard guard,
                                           AccessGrantFollower follower) {
        this.llmPriceRepository = llmPriceRepository;
        this.write = new DefinitionWrite(guard, follower);
    }

    /** A price moved to another config takes managing the one it leaves too. */
    @Override
    public void save(LlmPrice price) {
        Optional.ofNullable(price.id()).flatMap(llmPriceRepository::findById).ifPresent(stored -> write.manage(config(stored)));
        write.part(config(price), "price saved", () -> llmPriceRepository.save(price));
    }

    @Override
    public Optional<LlmPrice> findById(LlmPriceId id) {
        return llmPriceRepository.findById(id);
    }

    @Override
    public List<LlmPrice> findByConfigName(String configName) {
        return llmPriceRepository.findByConfigName(configName);
    }

    @Override
    public List<LlmPrice> findAll() {
        return llmPriceRepository.findAll();
    }

    @Override
    public void deleteById(LlmPriceId id) {
        llmPriceRepository.findById(id).ifPresent(stored ->
                write.part(config(stored), "price deleted", () -> llmPriceRepository.deleteById(id)));
    }

    private static AccessResource.LlmConfig config(LlmPrice price) {
        return AccessResource.LlmConfig.of(price.configName());
    }
}
