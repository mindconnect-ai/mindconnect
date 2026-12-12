package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;

/**
 * The stored LLM prices as the registry hands them out, to its {@code LlmPriceService} and to everybody else: a
 * price is part of the config it prices, so saving and deleting one needs {@code MANAGE} on that config — on
 * both, where a save moves it to another — as {@link AccessCheckedLlmConfigRepository} asks. Reading is not
 * checked: the costs of every session are reckoned with them.
 */
public final class AccessCheckedLlmPriceRepository implements LlmPriceRepository {

    private final LlmPriceRepository llmPriceRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public AccessCheckedLlmPriceRepository(LlmPriceRepository llmPriceRepository,
                                           Supplier<Optional<AccessGuard>> guard) {
        this.llmPriceRepository = llmPriceRepository;
        this.guard = guard;
    }


    @Override
    public void save(LlmPrice price) {
        Optional<LlmPrice> before = price.id() == null ? Optional.empty() : llmPriceRepository.findById(price.id());
        AccessCheckedLlmConfigRepository.manage(guard, before.orElse(price).configName());
        if (before.isPresent()) {
            AccessCheckedLlmConfigRepository.manage(guard, price.configName());
        }
        llmPriceRepository.save(price);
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
        llmPriceRepository.findById(id).ifPresent(stored -> AccessCheckedLlmConfigRepository.manage(guard, stored.configName()));
        llmPriceRepository.deleteById(id);
    }
}
