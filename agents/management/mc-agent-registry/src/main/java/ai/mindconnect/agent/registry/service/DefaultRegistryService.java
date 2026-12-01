package ai.mindconnect.agent.registry.service;

import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.ImportStatus;
import ai.mindconnect.agent.registry.domain.ImportedItem;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryException;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistryPackage;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The {@link RegistryService} of this module. */
public class DefaultRegistryService implements RegistryService {

    private static final Logger log = LoggerFactory.getLogger(RegistryService.class);

    /** Depth bound for the dependency walk — a guard, not a design limit. */
    private static final int MAX_DEPTH = 32;

    private final RegistrySourceRepository registrySourceRepository;
    private final RegistryClient client;
    private final Map<RegistryItemType, RegistryInstaller> installers =
            new EnumMap<>(RegistryItemType.class);

    public DefaultRegistryService(RegistrySourceRepository registrySourceRepository, RegistryClient client,
                           List<RegistryInstaller> installers) {
        this.registrySourceRepository = registrySourceRepository;
        this.client = client;
        for (RegistryInstaller installer : installers) {
            RegistryInstaller previous = this.installers.put(installer.type(), installer);
            if (previous != null) {
                log.warn("Two installers for {} — keeping {}", installer.type().wireName(),
                        installer.getClass().getSimpleName());
            }
        }
        log.info("Registry service ready: {} source(s), installers for {}",
                registrySourceRepository.findAll().size(), this.installers.keySet());
    }

    // ---------------------------------------------------------------- sources

    @Override
    public List<RegistrySource> sources() {
        return registrySourceRepository.findAll();
    }

    @Override
    public Optional<RegistrySource> findSource(RegistrySourceId id) {
        return registrySourceRepository.findById(id);
    }

    /** Adds a registry from the short form an operator types — see {@link RegistrySource#of}. */
    public RegistrySource addSource(String spec) {
        return registrySourceRepository.save(RegistrySource.of(spec));
    }

    @Override
    public RegistrySource saveSource(RegistrySource source) {
        return registrySourceRepository.save(source);
    }

    @Override
    public void deleteSource(RegistrySourceId id) {
        registrySourceRepository.deleteById(id);
    }

    // ---------------------------------------------------------------- reading

    @Override
    public RegistryIndex index(RegistrySourceId sourceId) {
        return client.fetchIndex(requireSource(sourceId));
    }

    @Override
    public List<RegistryEntry> search(RegistrySourceId sourceId, String query, RegistryItemType type) {
        return index(sourceId).search(query, type);
    }

    @Override
    public void refresh(RegistrySourceId sourceId) {
        client.refresh(requireSource(sourceId));
    }

    @Override
    public PackageContents packageContents(RegistrySourceId sourceId, RegistryEntry entry) {
        if (entry.type() != RegistryItemType.PACKAGE) {
            throw new RegistryException("'" + entry.id() + "' is a "
                    + entry.type().label().toLowerCase(Locale.ROOT) + ", not a package");
        }
        RegistrySource source = requireSource(sourceId);
        RegistryIndex index = client.fetchIndex(source);
        List<RegistryEntry> members = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        walk(entry, 0, false, new RegistryWalk(source, index, Set.of(), new LinkedHashSet<>(), new Visitor() {
            @Override
            public void entity(RegistryEntry member, boolean required) {
                members.add(member);
            }

            @Override
            public void excluded(RegistryEntry member) {
                // Nothing is left out of a preview.
            }

            @Override
            public void report(ImportedItem item) {
                if (item.status() != ImportStatus.FAILED) {
                    return;
                }
                if (item.type() == null) {
                    unresolved.add(item.entryId());
                } else {
                    throw new RegistryException(item.detail());
                }
            }
        }));
        return new PackageContents(members, unresolved, usedOutside(members));
    }

    /**
     * For each member that is already here, what still needs it if the package
     * goes — "Agent 'default-chat'" for the LLM config it runs on.
     *
     * <p>A user inside the package does not count by itself: removing both
     * halves leaves nothing dangling. It counts once it is itself used from
     * outside, because then it stays — the alias every agent runs on keeps the
     * config it delegates to. That is followed until nothing changes.
     */
    private Map<String, List<String>> usedOutside(List<RegistryEntry> members) {
        Map<String, RegistryEntry> memberByKey = new LinkedHashMap<>();
        members.forEach(member -> memberByKey.put(key(member.type(), member.name()), member));

        // Who refers to each member that is here, split by whether the user is in the package.
        Map<String, List<String>> outside = new LinkedHashMap<>();
        Map<String, List<RegistryEntry>> insideUsers = new LinkedHashMap<>();
        for (RegistryEntry member : members) {
            RegistryInstaller own = installers.get(member.type());
            if (own == null || !own.exists(member.name())) {
                continue;
            }
            for (RegistryInstaller installer : installers.values()) {
                for (String user : installer.referencesTo(member.type(), member.name())) {
                    RegistryEntry insider = memberByKey.get(key(installer.type(), user));
                    if (insider == null) {
                        outside.computeIfAbsent(member.id(), id -> new ArrayList<>())
                                .add(installer.type().label() + " '" + user + "'");
                    } else if (!insider.id().equals(member.id())) {
                        insideUsers.computeIfAbsent(member.id(), id -> new ArrayList<>()).add(insider);
                    }
                }
            }
        }

        Map<String, List<String>> usedBy = new LinkedHashMap<>(outside);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<String, List<RegistryEntry>> entry : insideUsers.entrySet()) {
                for (RegistryEntry insider : entry.getValue()) {
                    String label = insider.type().label() + " '" + insider.name() + "'";
                    List<String> labels = usedBy.get(entry.getKey());
                    if (usedBy.containsKey(insider.id()) && (labels == null || !labels.contains(label))) {
                        usedBy.computeIfAbsent(entry.getKey(), id -> new ArrayList<>()).add(label);
                        changed = true;
                    }
                }
            }
        }
        return usedBy;
    }

    private static String key(RegistryItemType type, String name) {
        return type.wireName() + ":" + name;
    }

    @Override
    public EntryStatus status(RegistryEntry entry) {
        if (entry.type() == RegistryItemType.PACKAGE) {
            return new EntryStatus(true, false);
        }
        RegistryInstaller installer = installers.get(entry.type());
        return installer == null
                ? new EntryStatus(false, false)
                : new EntryStatus(true, installer.exists(entry.name()));
    }

    /** The types this installation can install — a registry may offer more. */
    public Set<RegistryItemType> installableTypes() {
        return Set.copyOf(installers.keySet());
    }

    // -------------------------------------------------------------- importing

    @Override
    public ImportReport importEntry(RegistrySourceId sourceId, String entryId, ImportMode mode) {
        return importEntry(sourceId, entryId, mode, Set.of());
    }

    @Override
    public ImportReport importEntry(RegistrySourceId sourceId, String entryId, ImportMode mode,
                                    Set<String> excluded) {
        RegistrySource source = requireSource(sourceId);
        RegistryIndex index = client.fetchIndex(source);
        RegistryEntry entry = index.find(entryId).orElseThrow(() -> new RegistryException(
                "Registry '" + source.coordinates() + "' has no entry '" + entryId + "'"));
        ImportMode effectiveMode = mode == null ? ImportMode.SKIP_EXISTING : mode;
        Set<String> leftOut = new HashSet<>(excluded == null ? Set.of() : excluded);
        leftOut.remove(entryId);

        List<ImportedItem> items = new ArrayList<>();
        walk(entry, 0, false, new RegistryWalk(source, index, leftOut, new LinkedHashSet<>(), new Visitor() {
            @Override
            public void entity(RegistryEntry member, boolean required) {
                items.add(installOne(source, member, required ? ImportMode.SKIP_EXISTING : effectiveMode));
            }

            @Override
            public void excluded(RegistryEntry member) {
                items.add(ImportedItem.skipped(member, member.name(), "left out of this import"));
            }

            @Override
            public void report(ImportedItem item) {
                items.add(item);
            }
        }));
        ImportReport report = new ImportReport(sourceId.value(), entryId, items);
        log.info("Imported '{}' from {}: {}", entryId, source.coordinates(), report.summary());
        return report;
    }

    @Override
    public ImportReport importEntries(RegistrySourceId sourceId, List<String> entryIds, ImportMode mode) {
        RegistrySource source = requireSource(sourceId);
        RegistryIndex index = client.fetchIndex(source);
        ImportMode effectiveMode = mode == null ? ImportMode.SKIP_EXISTING : mode;

        List<ImportedItem> items = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        Visitor visitor = new Visitor() {
            @Override
            public void entity(RegistryEntry member, boolean required) {
                items.add(installOne(source, member, required ? ImportMode.SKIP_EXISTING : effectiveMode));
            }

            @Override
            public void excluded(RegistryEntry member) {
                items.add(ImportedItem.skipped(member, member.name(), "left out of this import"));
            }

            @Override
            public void report(ImportedItem item) {
                items.add(item);
            }
        };
        RegistryWalk walk = new RegistryWalk(source, index, Set.of(), visited, visitor);
        for (String entryId : entryIds == null ? List.<String>of() : entryIds) {
            Optional<RegistryEntry> entry = index.find(entryId);
            if (entry.isEmpty()) {
                items.add(ImportedItem.unresolved(entryId,
                        "not in this registry's index — the list it was chosen from is out of date"));
                continue;
            }
            walk(entry.get(), 0, false, walk);
        }
        ImportReport report = new ImportReport(sourceId.value(), null, items);
        log.info("Imported {} entries from {}: {}",
                entryIds == null ? 0 : entryIds.size(), source.coordinates(), report.summary());
        return report;
    }

    // --------------------------------------------------------------- removing

    @Override
    public ImportReport removeEntry(RegistrySourceId sourceId, String entryId, Set<String> kept) {
        RegistrySource source = requireSource(sourceId);
        RegistryIndex index = client.fetchIndex(source);
        RegistryEntry entry = index.find(entryId).orElseThrow(() -> new RegistryException(
                "Registry '" + source.coordinates() + "' has no entry '" + entryId + "'"));
        if (entry.type() != RegistryItemType.PACKAGE) {
            throw new RegistryException("Only a package can be removed; '" + entryId + "' is a "
                    + entry.type().label().toLowerCase(Locale.ROOT));
        }
        Set<String> leftOut = new HashSet<>(kept == null ? Set.of() : kept);
        leftOut.remove(entryId);

        List<RegistryEntry> toRemove = new ArrayList<>();
        List<ImportedItem> keptLines = new ArrayList<>();
        List<ImportedItem> problems = new ArrayList<>();
        walk(entry, 0, false, new RegistryWalk(source, index, leftOut, new LinkedHashSet<>(), new Visitor() {
            @Override
            public void entity(RegistryEntry member, boolean required) {
                toRemove.add(member);
            }

            @Override
            public void excluded(RegistryEntry member) {
                keptLines.add(ImportedItem.skipped(member, member.name(), "kept — left out of the removal"));
            }

            @Override
            public void report(ImportedItem item) {
                // A reference that names nothing has nothing here to delete.
                if (item.status() == ImportStatus.FAILED && item.type() != null) {
                    problems.add(item);
                }
            }
        }));

        List<ImportedItem> items = new ArrayList<>(problems);
        for (RegistryEntry member : toRemove.reversed()) {
            items.add(removeOne(source, member));
        }
        items.addAll(keptLines);
        ImportReport report = new ImportReport(sourceId.value(), entryId, items);
        log.info("Removed '{}' of {}: {}", entryId, source.coordinates(), report.summary());
        return report;
    }

    private ImportedItem removeOne(RegistrySource source, RegistryEntry entry) {
        RegistryInstaller installer = installers.get(entry.type());
        if (installer == null) {
            return ImportedItem.skipped(entry, entry.name(), "this installation has no "
                    + entry.type().label().toLowerCase(Locale.ROOT) + "s");
        }
        try {
            ImportedItem result = installer.remove(entry);
            return result != null ? result : ImportedItem.failed(entry, "the installer reported nothing");
        } catch (Exception e) {
            log.warn("Removing '{}' of {} failed", entry.id(), source.coordinates(), e);
            return ImportedItem.failed(entry, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** What the walk finds: an entity, one left out, or a line for the report. */
    private interface Visitor {
        /** @param required whether the walk came to it only because another entry requires it */
        void entity(RegistryEntry entry, boolean required);

        void excluded(RegistryEntry entry);

        void report(ImportedItem item);
    }

    /**
     * What stays the same while one walk recurses. {@code visited} holds the
     * entry ids already handled, so a diamond (two agents requiring the same
     * LLM alias) installs it once and a cycle terminates; walks that share it
     * install a shared requirement once.
     */
    private record RegistryWalk(RegistrySource source, RegistryIndex index, Set<String> excluded,
                                Set<String> visited, Visitor visitor) {
    }

    /**
     * One node of the walk: dependencies, then this entry.
     * {@code asRequirement} is passed down from the first requirement on: what a
     * requirement requires is a requirement too.
     */
    private void walk(RegistryEntry entry, int depth, boolean asRequirement, RegistryWalk walk) {
        if (!walk.visited().add(entry.id())) {
            return;
        }
        if (walk.excluded().contains(entry.id())) {
            walk.visitor().excluded(entry);
            return;
        }
        if (depth > MAX_DEPTH) {
            walk.visitor().report(ImportedItem.failed(entry,
                    "dependency chain deeper than " + MAX_DEPTH + " — stopped here"));
            return;
        }
        for (String required : entry.requires()) {
            Optional<RegistryEntry> dependency = walk.index().find(required);
            if (dependency.isEmpty()) {
                walk.visitor().report(ImportedItem.unresolved(required,
                        "required by '" + entry.id() + "' but not in this registry's index"));
                continue;
            }
            walk(dependency.get(), depth + 1, true, walk);
        }
        if (entry.type() == RegistryItemType.PACKAGE) {
            walkPackage(entry, depth, asRequirement, walk);
            return;
        }
        walk.visitor().entity(entry, asRequirement);
    }

    /** A package: read its manifest, then walk every member as an entry of its own. */
    private void walkPackage(RegistryEntry entry, int depth, boolean asRequirement, RegistryWalk walk) {
        RegistryPackage manifest;
        try {
            manifest = client.fetchPackage(walk.source(), entry.path());
        } catch (RuntimeException e) {
            walk.visitor().report(ImportedItem.failed(entry, "package manifest unreadable: " + e.getMessage()));
            return;
        }
        List<String> unresolved = new ArrayList<>();
        List<RegistryEntry> members = manifest.members(walk.index(), unresolved);
        for (String missing : unresolved) {
            walk.visitor().report(ImportedItem.unresolved(missing,
                    "listed by package '" + entry.name() + "' but not in this registry's index"));
        }
        if (members.isEmpty() && unresolved.isEmpty()) {
            walk.visitor().report(ImportedItem.skipped(entry, entry.name(), "the package lists nothing"));
            return;
        }
        for (RegistryEntry member : members) {
            walk(member, depth + 1, asRequirement, walk);
        }
    }

    /** One entity: fetch its file, hand it to the installer for its type. */
    private ImportedItem installOne(RegistrySource source, RegistryEntry entry, ImportMode mode) {
        RegistryInstaller installer = installers.get(entry.type());
        if (installer == null) {
            return ImportedItem.skipped(entry, entry.name(),
                    "this installation cannot import "
                            + entry.type().label().toLowerCase(Locale.ROOT) + "s");
        }
        try {
            String content = client.fetchText(source, entry.path());
            ImportedItem result = installer.install(entry, content, mode);
            return result != null ? result
                    : ImportedItem.failed(entry, "the installer reported nothing");
        } catch (Exception e) {
            log.warn("Importing '{}' from {} failed", entry.id(), source.coordinates(), e);
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return ImportedItem.failed(entry, message);
        }
    }

    private RegistrySource requireSource(RegistrySourceId id) {
        RegistrySource source = registrySourceRepository.findById(id).orElseThrow(() -> new RegistryException(
                "No registry '" + (id == null ? "null" : id.value()) + "' is configured"));
        if (!source.enabled()) {
            throw new RegistryException("Registry '" + source.name() + "' is disabled");
        }
        return source;
    }
}
