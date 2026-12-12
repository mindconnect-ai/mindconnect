package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.RegistryItemType;

/**
 * Registry admin UI: what an import button on the catalog started and what came of it, carried
 * into the redrawn catalog.
 */
record RegistryOutcome(String headline, RegistryItemType rubricToUnfold, ImportReport report, String whyNotRun) {
}
