package org.rutebanken.tiamat.auth;

import org.locationtech.jts.geom.Point;
import org.rutebanken.tiamat.diff.generic.SubmodeEnumuration;
import org.rutebanken.tiamat.model.EntityStructure;
import org.rutebanken.tiamat.model.Parking;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.model.StopTypeEnumeration;
import org.springframework.security.access.AccessDeniedException;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Authorization service interface for managing authorization of users to perform operations
 * on entities.
 */
public interface AuthorizationService {

    /**
     * Checks if the current user has permission to edit any entity.
     *
     * @return {@code true} if the user can edit all entities, otherwise {@code false}.
     */
    boolean canEditAllEntities();

    /**
     * Checks if the current user has permission to edit all the given entities.
     *
     * @param entities The collection of entities to check.
     * @return {@code true} if the user can edit all entities, otherwise {@code false}.
     */
    boolean canEditEntities(Collection<? extends EntityStructure> entities);

    /*
     * Verify that the current user has edit rights on all the given entities.
     *
     * @param entities The collection of entities to verify.
     * @throws AccessDeniedException if the user lacks the necessary permissions.
     */
    void verifyCanEditEntities(Collection<? extends EntityStructure> entities);

    /**
     * Ensures that the current user has delete rights on all the given entities.
     *
     * @param entities The collection of entities to verify.
     * @throws AccessDeniedException if the user lacks the necessary permissions.
     */
    void verifyCanDeleteEntities(Collection<? extends EntityStructure> entities);

    /**
     * Checks if the current user has the right to delete the given entity.
     *
     * @param entity The entity to check.
     * @return {@code true} if the user can delete the entity, otherwise {@code false}.
     */
    boolean canDeleteEntity(EntityStructure entity);

    /**
     * Checks if the current user has the right to edit the given entity.
     *
     * @param entity The entity to check.
     * @return {@code true} if the user can edit the entity, otherwise {@code false}.
     */
    boolean canEditEntity(EntityStructure entity);

    /**
     * Checks if the current user has the right to edit an entity located at the given point.
     *
     * @param point The geographic location of the entity.
     * @return {@code true} if the user can edit the entity at the specified location, otherwise {@code false}.
     */
    boolean canEditEntity(Point point);

    /**
     * Retrieves the set of allowed stop place types for the given entity.
     *
     * @param entity The entity for which allowed stop place types should be retrieved.
     * @return A set of allowed stop place types.
     */
    Set<StopTypeEnumeration> getAllowedStopPlaceTypes(EntityStructure entity);

    /**
     * Retrieves the allowed stop place types for a specific location based on the user's permissions.
     *
     * @param canEdit Whether the user has edit rights at the location.
     * @param point   The geographic location.
     * @return A set of allowed stop place types for the given location.
     */
    Set<StopTypeEnumeration> getLocationAllowedStopPlaceTypes(boolean canEdit, Point point);

    /**
     * Retrieves the set of banned stop place types for the given entity.
     *
     * @param entity The entity for which banned stop place types should be retrieved.
     * @return A set of banned stop place types.
     */
    Set<StopTypeEnumeration> getBannedStopPlaceTypes(EntityStructure entity);

    /**
     * Retrieves the banned stop place types for a specific location based on the user's permissions.
     *
     * @param canEdit Whether the user has edit rights at the location.
     * @param point   The geographic location.
     * @return A set of banned stop place types for the given location.
     */
    Set<StopTypeEnumeration> getLocationBannedStopPlaceTypes(boolean canEdit, Point point);

    /**
     * Retrieves the set of allowed submodes for the given entity.
     *
     * @param entity The entity for which allowed submodes should be retrieved.
     * @return A set of allowed submodes.
     */
    Set<SubmodeEnumuration> getAllowedSubmodes(EntityStructure entity);

    /**
     * Retrieves the allowed submodes for a specific location based on the user's permissions.
     *
     * @param canEdit Whether the user has edit rights at the location.
     * @param point   The geographic location.
     * @return A set of allowed submodes for the given location.
     */
    Set<SubmodeEnumuration> getLocationAllowedSubmodes(boolean canEdit, Point point);

    /**
     * Retrieves the set of banned submodes for the given entity.
     *
     * @param entity The entity for which banned submodes should be retrieved.
     * @return A set of banned submodes.
     */
    Set<SubmodeEnumuration> getBannedSubmodes(EntityStructure entity);

    /**
     * Retrieves the banned submodes for a specific location based on the user's permissions.
     *
     * @param canEdit Whether the user has edit rights at the location.
     * @param point   The geographic location.
     * @return A set of banned submodes for the given location.
     */
    Set<SubmodeEnumuration> getLocationBannedSubmodes(boolean canEdit, Point point);

     /**
      * Checks if the current user is accessing the system as a guest.
      *
      * @return {@code true} if the user is a guest, otherwise {@code false}.
      */
    boolean isGuest();

    /**
     * Checks if the current user has permission to use the write API.
     *
     * @return {@code true} if the user can use the write API, otherwise {@code false}.
     */
    boolean canUseWriteApi();

    /**
     * Verifies that the current user may save a version of the given parking.
     * By default, the user needs permission to edit the parent stop place.
     * An implementation can override it to authorize the parking itself.
     *
     * @param parking The parking to save.
     * @param parent  The stop place that the parking refers to.
     * @throws AccessDeniedException if the user lacks the necessary permissions.
     */
    default void verifyCanEditParking(Parking parking, StopPlace parent) {
        verifyCanEditEntities(List.of(parent));
    }

    /**
     * Verifies that the current user may delete the given parking.
     * By default, the user needs permission to edit the parent stop place.
     * An implementation can override it to authorize the parking itself.
     *
     * @param parking The parking to delete.
     * @param parent  The stop place that the parking refers to.
     * @throws AccessDeniedException if the user lacks the necessary permissions.
     */
    default void verifyCanDeleteParking(Parking parking, StopPlace parent) {
        verifyCanEditEntities(List.of(parent));
    }

    /**
     * Checks if the current user may save a version of the given parking.
     * It gives the same answer as {@link #verifyCanEditParking}, without an exception.
     *
     * @param parking The parking to check.
     * @param parent  The stop place that the parking refers to.
     * @return {@code true} if the user can edit the parking, otherwise {@code false}.
     */
    default boolean canEditParking(Parking parking, StopPlace parent) {
        return canEditEntity(parent);
    }

    /**
     * Checks if the current user may delete the given parking.
     * It gives the same answer as {@link #verifyCanDeleteParking}, without an exception.
     *
     * @param parking The parking to check.
     * @param parent  The stop place that the parking refers to.
     * @return {@code true} if the user can delete the parking, otherwise {@code false}.
     */
    default boolean canDeleteParking(Parking parking, StopPlace parent) {
        return canEditEntity(parent);
    }
}
