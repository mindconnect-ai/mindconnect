package ai.mindconnect.vectorstore.domain;

import java.util.Optional;

/**
 * Picks members of a store by what a caller knows of them: the id, and as much of type, source and
 * container as it takes to tell them apart — a file needs only its id, a mail may need its folder as
 * well. What a search hit prints ({@link #describe}) is enough to select it again.
 *
 * @param id        the entity's id (required)
 * @param type      the kind; empty for any
 * @param source    the account or store it comes from; empty for any
 * @param container the folder, calendar or list it lies in; empty for any
 */
public record EntitySelector(String id, Optional<EntityType> type, Optional<String> source,
                             Optional<String> container) {

    public EntitySelector {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("An entity selector needs an id");
        }
    }

    /** Every member with this id. */
    public static EntitySelector of(String id) {
        return new EntitySelector(id, Optional.empty(), Optional.empty(), Optional.empty());
    }

    public EntitySelector withType(EntityType type) {
        return new EntitySelector(id, Optional.of(type), source, container);
    }

    public EntitySelector withSource(String source) {
        return new EntitySelector(id, type, Optional.of(source), container);
    }

    public EntitySelector withContainer(String container) {
        return new EntitySelector(id, type, source, Optional.of(container));
    }

    public boolean matches(EntityRef ref) {
        return id.equals(ref.id())
                && type.map(ref.type()::equals).orElse(true)
                && source.map(ref.source()::equals).orElse(true)
                && container.map(ref.container()::equals).orElse(true);
    }

    /** How a hit names its entity — {@code file file-1}, {@code mail email.freemail/INBOX 7-1}. */
    public static String describe(EntityRef ref) {
        String where = ref.type() == EntityType.FILE || ref.type() == EntityType.DOCUMENT ? ""
                : ref.source() + (ref.container().isEmpty() ? "" : "/" + ref.container()) + " ";
        return ref.type().wireName() + " " + where + ref.id();
    }
}
