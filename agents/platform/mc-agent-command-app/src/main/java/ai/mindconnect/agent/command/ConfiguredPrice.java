package ai.mindconnect.agent.command;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.plugin.llm.SessionUsageMapper;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmCostService;
import ai.mindconnect.llm.management.service.DefaultLlmCostService;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.scope.TenantScope;

/**
 * The prices of the home: every {@code llm-prices/*.json} in the stored form of an {@link LlmPrice}
 * — the format the Admin UI's file store keeps them in — and what a usage costs at them, as
 * {@link LlmCostService} prices it over the home's configs and these prices. A home without the
 * directory has no prices, and every usage is unpriced.
 */
final class ConfiguredPrice {

    static final String PRICE_DIRECTORY = "llm-prices";

    private ConfiguredPrice() {
    }

    /** @throws CommandException with {@link ExitCode#WRONG_CALL} for a price or model file that cannot be read */
    static LlmCost cost(Path home, SessionUsage usage) {
        // The configs only say which config an alias points at; no variable of theirs is resolved.
        InMemoryLlmConfigRepository inMemoryLlmConfigRepository = InMemoryLlmConfigRepository.of(
                new ConfiguredModel(EnvVarResolver.system()).configs(home).toArray(LlmConfig[]::new));
        InMemoryLlmPriceRepository inMemoryLlmPriceRepository = new InMemoryLlmPriceRepository(TenantScope.local());
        prices(home).forEach(inMemoryLlmPriceRepository::save);
        return new DefaultLlmCostService(inMemoryLlmPriceRepository, inMemoryLlmConfigRepository).getCost(SessionUsageMapper.llmUsages(usage));
    }

    private static List<LlmPrice> prices(Path home) {
        Path directory = home.resolve(PRICE_DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        ObjectMapper mapper = new JsonMapperFactory(List.of(new LlmJsonModule(), new JavaTimeModule())).create();
        List<LlmPrice> prices = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(each -> each.getFileName().toString().endsWith(".json")).sorted().toList()) {
                prices.add(read(mapper, file));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + directory, e);
        }
        return prices;
    }

    private static LlmPrice read(ObjectMapper mapper, Path file) {
        try {
            return mapper.readValue(file.toFile(), LlmPrice.class);
        } catch (IOException e) {
            throw CommandException.of(ExitCode.WRONG_CALL, "Cannot read the price " + file + ": " + e.getMessage());
        }
    }
}
