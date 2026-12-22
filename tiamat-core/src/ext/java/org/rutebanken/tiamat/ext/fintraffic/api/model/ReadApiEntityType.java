package org.rutebanken.tiamat.ext.fintraffic.api.model;

/**
 * An entity type that a Read API request can select with the {@code entityTypes} parameter.
 * Each constant has the name of a NeTEx element.
 */
public enum ReadApiEntityType {
    Parking;

    /**
     * Returns the constant with this exact name.
     * The match is case-sensitive.
     *
     * @param value the NeTEx element name
     * @throws IllegalArgumentException when no constant has this name, or when the value is null
     */
    public static ReadApiEntityType fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Entity type is null");
        }
        for (ReadApiEntityType type : values()) {
            if (type.name().equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown entity type: " + value);
    }
}
