package ai.mindconnect.agent.registry.port.in;

import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryException;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Browsing and importing registries — the one place that knows the order of
 * things.
 *
 * <p>Importing an entry is rarely importing a file. An entry may
 * {@code require} others, and a package is nothing but a list of members, each
 * of which may require more. So an import is a walk: dependencies first, then
 * the entry, every node visited once, cycles broken by the visited set rather
 * than by a stack overflow. What each node's file means is the
 * {@link RegistryInstaller}'s business; this class never parses an entity.
 *
 * <p>Nothing installs itself. A registry is a repository on the internet whose
 * agents carry system prompts and whose packages pull in more of them —
 * reading one is safe, and installing one is a decision a person makes, per
 * entry, with the report in front of them.
 */
public interface RegistryService {

    /**
     * @param members    the entities a package import installs, in order
     * @param unresolved referenced ids the index has no entry for
     * @param usedBy     per member entry id, what outside the package uses the
     *                   entity of that name here; members nothing else uses are absent
     */
    record PackageContents(List<RegistryEntry> members, List<String> unresolved,
                                  Map<String, List<String>> usedBy) {
        public PackageContents {
            members = List.copyOf(members);
            unresolved = List.copyOf(unresolved);
            usedBy = usedBy == null ? Map.of() : Map.copyOf(usedBy);
        }

        public PackageContents(List<RegistryEntry> members, List<String> unresolved) {
            this(members, unresolved, Map.of());
        }

        /** What outside the package uses that member; empty when nothing does. */
        public List<String> usedBy(String entryId) {
            return usedBy.getOrDefault(entryId, List.of());
        }
    }

    /**
     * @param installable whether this installation can install this type at all
     * @param present     whether something of that name is already here
     */
    record EntryStatus(boolean installable, boolean present) {
    }

    /** Every configured registry, enabled or not. */
    List<RegistrySource> sources();

    Optional<RegistrySource> findSource(RegistrySourceId id);

    RegistrySource saveSource(RegistrySource source);

    void deleteSource(RegistrySourceId id);

    /**
     * The source's index.
     *
     * @throws RegistryException when there is no such source, it is disabled,
     *         or the repository cannot be read
     */
    RegistryIndex index(RegistrySourceId sourceId);

    /** The entries of that source matching {@code query} and, when given, {@code type}. */
    List<RegistryEntry> search(RegistrySourceId sourceId, String query, RegistryItemType type);

    /** Drops what is cached for a source, so the next read goes to the repository. */
    void refresh(RegistrySourceId sourceId);

    /**
     * What importing a package would install: every entity the import walks
     * to — its members and whatever they require, in install order, each once —
     * and the references that named nothing. The same walk as
     * {@link #importEntry}, without installing, so a screen can show what is
     * already here before anybody chooses what to leave out.
     *
     * @throws RegistryException when there is no such source, the entry is not
     *         a package, or the index or a manifest cannot be read
     */
    PackageContents packageContents(RegistrySourceId sourceId, RegistryEntry entry);

    /**
     * What this installation would do with the entry right now: whether an
     * entity of that name is already here, and whether there is an installer
     * for its type at all. For a screen that wants to warn before anybody
     * presses Import.
     */
    EntryStatus status(RegistryEntry entry);

    /**
     * Imports one entry and everything it needs: its {@code requires} first,
     * then the entry itself; a package instead walks its members, each with
     * their own requires.
     *
     * <p>{@link ImportMode#OVERWRITE} replaces what was asked for — the entry,
     * or a package's members — and nothing else: what is merely required is
     * installed when it is missing and left alone when it is here. An LLM
     * config several agents share is not reset because one of them was.
     *
     * <p>Never throws for a member that fails — the report carries a
     * {@code FAILED} line and the walk goes on, because the members are
     * independent entities in independent stores and stopping at the first
     * failure would leave a half-installed set with no record of what landed.
     *
     * @throws RegistryException when there is no such source or entry, or the
     *         index cannot be read — nothing was installed then
     */
    ImportReport importEntry(RegistrySourceId sourceId, String entryId, ImportMode mode);

    /**
     * Imports the entry as {@link #importEntry(RegistrySourceId, String, ImportMode)}
     * does, leaving out the entries named in {@code excluded}. A left-out entry
     * is not installed at all — not as a package member, and not as what
     * another entry requires — and the report says so; what only it required is
     * not walked to either.
     *
     * @param excluded entry ids not to install; the entry itself cannot be one
     */
    ImportReport importEntry(RegistrySourceId sourceId, String entryId, ImportMode mode,
                                    Set<String> excluded);

    /**
     * Imports several entries in one walk — what a rubric's "import what is
     * missing" button asks for.
     *
     * <p>One walk, not one per entry: the visited set spans the whole set, so
     * the LLM config three of the agents require is installed once and the
     * report says so once. Order is the order given, dependencies before the
     * entry that needs them, as everywhere else.
     *
     * <p>An id that names nothing is a {@code FAILED} line and the rest goes
     * on, because a stale index entry is no reason to leave the other nine
     * uninstalled.
     *
     * @throws RegistryException when there is no such source or the index
     *         cannot be read — nothing was installed then
     */
    ImportReport importEntries(RegistrySourceId sourceId, List<String> entryIds, ImportMode mode);

    /**
     * Removes a package from this installation: deletes what its import would
     * install — the set its Contents tab shows — except the entries in
     * {@code kept}. Deletion runs in reverse install order, so a workflow goes
     * before the agents it calls and an agent before the LLM config it runs on.
     * An entry that is not here is skipped; one a store refuses is a
     * {@code FAILED} line, and the rest goes on.
     *
     * <p>Nothing checks what else uses a deleted entity. An agent outside the
     * package that names a deleted LLM config stops working — that is what the
     * checkboxes are for.
     *
     * @param kept entry ids to leave in place
     * @throws RegistryException when there is no such source or entry, the entry
     *         is not a package, or the index cannot be read — nothing was removed then
     */
    ImportReport removeEntry(RegistrySourceId sourceId, String entryId, Set<String> kept);
}
