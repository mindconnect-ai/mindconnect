package ai.mindconnect.vectorstore.domain;

import java.util.Arrays;

import ai.mindconnect.common.JsonByWireName;

/**
 * The kind of entity an {@link EntityRef} names: the kinds this repository indexes. In JSON and in
 * the {@code entity_type} column it is its wire name.
 */
@JsonByWireName
public enum EntityType {
    /** A stored file, by its {@code FileId}. */
    FILE("file"),
    /** Text written straight into a vector store — by {@code vector_upsert}, say — with no file behind it. */
    DOCUMENT("document"),
    MAIL("mail"),
    CALENDAR_EVENT("calendar-event"),
    TODO("todo"),
    DRIVE_ITEM("drive-item");

    private final String wireName;

    EntityType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    /** The type spelled {@code wireName}. */
    public static EntityType fromWire(String wireName) {
        return Arrays.stream(values()).filter(type -> type.wireName.equals(wireName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No entity type '" + wireName + "'"));
    }

    @Override
    public String toString() {
        return wireName;
    }
}
