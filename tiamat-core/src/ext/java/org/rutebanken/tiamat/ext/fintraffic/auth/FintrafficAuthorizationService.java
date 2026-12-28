package org.rutebanken.tiamat.ext.fintraffic.auth;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import org.locationtech.jts.geom.Point;
import org.rutebanken.tiamat.auth.AuthorizationService;
import org.rutebanken.tiamat.diff.generic.SubmodeEnumuration;
import org.rutebanken.tiamat.exporter.params.ExportParams;
import org.rutebanken.tiamat.exporter.params.TopographicPlaceSearch;
import org.rutebanken.tiamat.model.EntityStructure;
import org.rutebanken.tiamat.model.FareZone;
import org.rutebanken.tiamat.model.Parking;
import org.rutebanken.tiamat.model.Site_VersionStructure;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.model.StopTypeEnumeration;
import org.rutebanken.tiamat.model.TopographicPlace;
import org.rutebanken.tiamat.model.TopographicPlaceTypeEnumeration;
import org.rutebanken.tiamat.model.Zone_VersionStructure;
import org.rutebanken.tiamat.repository.TopographicPlaceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;

import javax.annotation.Nonnull;
import java.time.Duration;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

import static org.rutebanken.tiamat.ext.fintraffic.auth.TrivoreAuthorizations.ENTITY_TYPE_ALL;
import static org.rutebanken.tiamat.ext.fintraffic.auth.TrivoreAuthorizations.TRANSPORT_MODE_ALL;
import static org.rutebanken.tiamat.ext.fintraffic.auth.TrivorePermission.ADMINISTER;
import static org.rutebanken.tiamat.ext.fintraffic.auth.TrivorePermission.MANAGE;

public class FintrafficAuthorizationService implements AuthorizationService {
    private static final Set<StopTypeEnumeration> ALL_STOP_PLACE_TYPES = EnumSet.allOf(StopTypeEnumeration.class);

    private final Logger logger = LoggerFactory.getLogger(FintrafficAuthorizationService.class);

    private final TrivoreAuthorizations trivoreAuthorizations;

    private final TopographicPlaceRepository topographicPlaceRepository;

    private final boolean codespaceAuthorizationEnabled;

    private final boolean municipalityAuthorizationEnabled;

    private final boolean multiModalStopPlaceSupportDisabled;

    private final LoadingCache<String, List<TopographicPlace>> fintrafficAdministrativeZoneCache;

    private final LoadingCache<String, Optional<TopographicPlace>> municipalityCache;

    public FintrafficAuthorizationService(TrivoreAuthorizations trivoreAuthorizations,
                                          TopographicPlaceRepository topographicPlaceRepository,
                                          boolean codespaceAuthorizationEnabled,
                                          boolean municipalityAuthorizationEnabled,
                                          boolean multiModalStopPlaceSupportDisabled) {
        this.trivoreAuthorizations = trivoreAuthorizations;
        this.topographicPlaceRepository = topographicPlaceRepository;
        this.codespaceAuthorizationEnabled = codespaceAuthorizationEnabled;
        this.municipalityAuthorizationEnabled = municipalityAuthorizationEnabled;
        this.multiModalStopPlaceSupportDisabled = multiModalStopPlaceSupportDisabled;
        logger.info("FintrafficAuthorizationService initialized: codespace authorization={}, municipality authorization={}",
                codespaceAuthorizationEnabled, municipalityAuthorizationEnabled);
        this.fintrafficAdministrativeZoneCache = CacheBuilder.newBuilder()
                .maximumSize(100)
                .expireAfterWrite(Duration.ofMinutes(10))
                .build(new CacheLoader<>() {
                    @Override
                    @Nonnull
                    public List<TopographicPlace> load(@Nonnull String codespace) {
                        return loadTopographicPlaces(codespace);
                    }
                });
        this.municipalityCache = CacheBuilder.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofMinutes(10))
                .build(new CacheLoader<>() {
                    @Override
                    @Nonnull
                    public Optional<TopographicPlace> load(@Nonnull String municipalityCode) {
                        return loadMunicipalityTopographicPlace(municipalityCode);
                    }
                });
    }

    @Override
    public boolean canEditAllEntities() {
        return trivoreAuthorizations.hasAccess(ENTITY_TYPE_ALL, TRANSPORT_MODE_ALL, MANAGE);
    }

    @Override
    public boolean canEditEntities(Collection<? extends EntityStructure> entities) {
        return entities.stream().allMatch(e -> canEditEntity(e, true));
    }

    @Override
    public void verifyCanEditEntities(Collection<? extends EntityStructure> entities) {
        if (!canEditEntities(entities)) {
            throw new AccessDeniedException("current user is not allowed to edit entities");
        }
    }

    @Override
    public void verifyCanDeleteEntities(Collection<? extends EntityStructure> entities) {
        if (!entities.stream().allMatch(e -> this.canDeleteEntity(e, true))) {
            throw new AccessDeniedException("current user is not allowed to delete entities");
        }
    }

    @Override
    public boolean canDeleteEntity(EntityStructure entity) {
        return this.canDeleteEntity(entity, false);
    }

    private boolean canDeleteEntity(EntityStructure entity, boolean logAuthorizationCheck) {
        return trivoreAuthorizations.hasAccess(detectEntityType(entity), detectTransportMode(entity), ADMINISTER, logAuthorizationCheck);
    }

    @Override
    public boolean canEditEntity(EntityStructure entity) {
       return canEditEntity(entity, false);
    }

    private boolean canEditEntity(EntityStructure entity, boolean logAuthorizationCheck) {
        switch (entity) {
            case null -> {
                return true;
            }
            case TopographicPlace tp -> {
                return trivoreAuthorizations.hasAccess(ENTITY_TYPE_ALL, TRANSPORT_MODE_ALL, ADMINISTER);
            }
            case FareZone fz -> {
                return trivoreAuthorizations.hasAccess(ENTITY_TYPE_ALL, TRANSPORT_MODE_ALL, ADMINISTER);
            }
            case StopPlace stop when stop.isParentStopPlace() && multiModalStopPlaceSupportDisabled -> {
                logger.warn("Access denied to entity {} because it is a parent StopPlace and multi-modal StopPlace support is disabled.", entity);
                return false;
            }
            default -> {
            }
        }

        boolean isParentStopPlaceWithChildStops = entity instanceof StopPlace stop && stop.isParentStopPlace() && stop.getChildren() != null && !stop.getChildren().isEmpty();

        if (entity instanceof StopPlace stop && isParentStopPlaceWithChildStops) {
            if (!canEditChildStops(stop, logAuthorizationCheck)) {
                return false;
            }
        } else if (!trivoreAuthorizations.hasAccess(detectEntityType(entity), detectTransportMode(entity), MANAGE, logAuthorizationCheck)) {
            // For other entities, check the transport mode and entity type directly
            return false;
        }

        if (entity instanceof StopPlace stop) {
            return canEditNestedEntities(stop, logAuthorizationCheck) && isInsideUserArea(stop, logAuthorizationCheck);
        }
        if (entity instanceof Parking parking) {
            return isParkingInsideUserArea(parking, logAuthorizationCheck);
        }
        if (entity instanceof Zone_VersionStructure zone) {
            return isInsideUserArea(zone, logAuthorizationCheck);
        }
        return true;
    }

    /**
     * Returns true when the user may edit every child stop place and every quay of the stop place.
     */
    private boolean canEditNestedEntities(StopPlace stop, boolean logAuthorizationCheck) {
        return stop.getChildren().stream().allMatch(e -> canEditEntity(e, logAuthorizationCheck))
                && stop.getQuays().stream().allMatch(e -> canEditEntity(e, logAuthorizationCheck));
    }

    private boolean isInsideUserArea(Zone_VersionStructure zone, boolean logAuthorizationCheck) {
        Point centroid = zone.getCentroid();
        if (centroid != null) {
            return canEditEntity(centroid, logAuthorizationCheck);
        }
        if (zone instanceof Site_VersionStructure site && site.getParentSiteRef() != null) {
            // A child site with no centroid inherits the area check of its parent
            return true;
        }
        if (canEditWithoutCentroid()) {
            return true;
        }
        logger.warn("Entity {} has no centroid and no parent site ref — denying edit.", zone.getNetexId());
        return false;
    }

    private boolean isParkingInsideUserArea(Parking parking, boolean logAuthorizationCheck) {
        Point centroid = parking.getCentroid();
        if (centroid != null) {
            return canEditEntity(centroid, logAuthorizationCheck);
        }
        // Saving a parking never checks the parent's area, so a parking with no centroid needs an administrator
        if (canEditWithoutCentroid()) {
            return true;
        }
        logger.warn("Parking {} has no centroid — denying edit.", parking.getNetexId());
        return false;
    }

    private boolean canEditWithoutCentroid() {
        return trivoreAuthorizations.hasAccess(ENTITY_TYPE_ALL, TRANSPORT_MODE_ALL, ADMINISTER);
    }

    /**
     * Check if the user has permission to edit the child stops of a parent stop place.
     * This is used to determine if the user can edit a parent stop place when it contains child stops that the user does not have access to.
     * @param stopPlace the parent stop place to check the child stops of
     * @param logAuthorizationCheck
     * @return true if the user has permission to edit all child stops, otherwise false
     */
    private boolean canEditChildStops(StopPlace stopPlace, boolean logAuthorizationCheck) {
        // For parent stop places, require manage access to all transport modes and entity types of the children
        // This is because parent stop places do not have transport modes set
        return stopPlace.getChildren().stream().allMatch(e -> trivoreAuthorizations.hasAccess(detectEntityType(stopPlace), detectTransportMode(e), MANAGE, logAuthorizationCheck));
    }

    private static String detectEntityType(EntityStructure entity) {
        return entity.getClass().getSimpleName();
    }

    private static String detectTransportMode(EntityStructure entity) {
        return switch (entity) {
            case StopPlace sp -> Optional.ofNullable(sp.getTransportMode()).map(Enum::name).orElse(TRANSPORT_MODE_ALL);
            default -> TRANSPORT_MODE_ALL;
        };
    }

    @Override
    public boolean canEditEntity(Point point) {
        return canEditEntity(point, false);
    }

    private boolean canEditEntity(Point point, boolean logAuthorizationCheck) {
        logger.trace("FintrafficAuthorizationService.canEditEntity({})", point);
        return (municipalityAuthorizationEnabled && canEditEntityByMunicipalityCode(point, logAuthorizationCheck))
                || (codespaceAuthorizationEnabled && canEditEntityByCodespace(point, logAuthorizationCheck));
    }

    private boolean canEditEntityByCodespace(Point point, boolean logAuthorizationCheck) {
        Set<String> accessibleCodespaces = trivoreAuthorizations.getAccessibleCodespaces();
        if (accessibleCodespaces.isEmpty()) {
            logger.trace("FintrafficAuthorizationService.canEditEntityByCodespace({}) codespaces is empty", point);
            return false;
        }
        boolean result = accessibleCodespaces.stream().anyMatch(codespace ->
                {
                    try {
                        List<TopographicPlace> topographicPlacesForCodespace = fintrafficAdministrativeZoneCache.get(codespace);
                        return topographicPlacesForCodespace.stream().anyMatch(tp -> tp.getGeometry() != null && tp.getGeometry().contains(point));
                    } catch (ExecutionException e) {
                        logger.warn("Failed to fetch topographic places for codespaces [{}]", accessibleCodespaces, e);
                        return false;
                    }
                }
        );
        if (logAuthorizationCheck && result) {
            logger.info("User [{}] with codespaces {} is allowed to edit entity at point {} (codespace check).",
                    TrivoreAuthorizations.getCurrentSubject(), accessibleCodespaces, point);
        }
        return result;
    }

    private boolean canEditEntityByMunicipalityCode(Point point, boolean logAuthorizationCheck) {
        Set<String> municipalityCodes = trivoreAuthorizations.getAccessibleMunicipalityCodes();
        if (municipalityCodes.isEmpty()) {
            logger.trace("FintrafficAuthorizationService.canEditEntityByMunicipalityCode({}) municipalityCodes is empty", point);
            return false;
        }
        boolean result = municipalityCodes.stream().anyMatch(code -> {
            try {
                Optional<TopographicPlace> tp = municipalityCache.get(code);
                return tp.isPresent() && tp.get().getGeometry() != null && tp.get().getGeometry().contains(point);
            } catch (ExecutionException e) {
                logger.warn("Failed to fetch municipality TopographicPlace for code [{}]", code, e);
                return false;
            }
        });
        if (logAuthorizationCheck && result) {
            logger.info("User [{}] with municipalityCodes {} is allowed to edit entity at point {} (municipality check).",
                    TrivoreAuthorizations.getCurrentSubject(), municipalityCodes, point);
        }
        return result;
    }

    private List<TopographicPlace> loadTopographicPlaces(String codespace) {
        logger.trace("FintrafficAuthorizationService.loadTopographicPlaces({})", codespace);
        List<TopographicPlace> topographicPlaces = topographicPlaceRepository.findTopographicPlace(
                TopographicPlaceSearch.newTopographicPlaceSearchBuilder().versionValidity(ExportParams.VersionValidity.CURRENT).build()
        );
        return topographicPlaces.stream()
                .filter(tp -> tp.getTopographicPlaceType().equals(TopographicPlaceTypeEnumeration.REGION))
                .filter(tp -> tp.getKeyValues().get("codespace").getItems().contains(codespace))
                .peek(Zone_VersionStructure::getGeometry) // Prefetch geometry
                .collect(Collectors.toList());
    }

    private Optional<TopographicPlace> loadMunicipalityTopographicPlace(String municipalityCode) {
        logger.trace("FintrafficAuthorizationService.loadMunicipalityTopographicPlace({})", municipalityCode);
        List<TopographicPlace> topographicPlaces = topographicPlaceRepository.findTopographicPlace(
                TopographicPlaceSearch.newTopographicPlaceSearchBuilder().versionValidity(ExportParams.VersionValidity.CURRENT).build()
        );
        return topographicPlaces.stream()
                .filter(tp -> tp.getTopographicPlaceType().equals(TopographicPlaceTypeEnumeration.MUNICIPALITY))
                .filter(tp -> tp.getPrivateCode() != null && municipalityCode.equals(tp.getPrivateCode().getValue()))
                .peek(Zone_VersionStructure::getGeometry) // Prefetch geometry
                .findFirst();
    }

    @Override
    public Set<StopTypeEnumeration> getAllowedStopPlaceTypes(EntityStructure entity) {
        logger.trace("FintrafficAuthorizationService.getAllowedStopPlaceTypes({}, {})", entity.getId(), entity.getNetexId());
        return ALL_STOP_PLACE_TYPES;
    }

    @Override
    public Set<StopTypeEnumeration> getLocationAllowedStopPlaceTypes(boolean canEdit, Point point) {
        logger.trace("FintrafficAuthorizationService.getLocationAllowedStopPlaceTypes({}, {})", canEdit, point);
        return ALL_STOP_PLACE_TYPES;
    }

    @Override
    public Set<StopTypeEnumeration> getBannedStopPlaceTypes(EntityStructure entity) {
        logger.trace("FintrafficAuthorizationService.getBannedStopPlaceTypes({}, {})", entity.getId(), entity.getNetexId());
        return Set.of();
    }

    @Override
    public Set<StopTypeEnumeration> getLocationBannedStopPlaceTypes(boolean canEdit, Point point) {
        logger.trace("FintrafficAuthorizationService.getLocationBannedStopPlaceTypes({}, {})", canEdit, point);
        return Set.of();
    }

    @Override
    public Set<SubmodeEnumuration> getAllowedSubmodes(EntityStructure entity) {
        logger.trace("FintrafficAuthorizationService.getAllowedSubmodes({}, {})", entity.getId(), entity.getNetexId());
        return Set.of();
    }

    @Override
    public Set<SubmodeEnumuration> getLocationAllowedSubmodes(boolean canEdit, Point point) {
        logger.trace("FintrafficAuthorizationService.getLocationAllowedSubmodes({}, {})", canEdit, point);
        return Set.of();
    }

    @Override
    public Set<SubmodeEnumuration> getBannedSubmodes(EntityStructure entity) {
        logger.trace("FintrafficAuthorizationService.getBannedSubmodes({}, {})", entity.getId(), entity.getNetexId());
        return Set.of();
    }

    @Override
    public Set<SubmodeEnumuration> getLocationBannedSubmodes(boolean canEdit, Point point) {
        logger.trace("FintrafficAuthorizationService.getLocationBannedSubmodes({}, {})", canEdit, point);
        return Set.of();
    }

    @Override
    public boolean isGuest() {
        return !trivoreAuthorizations.isAuthenticated();
    }

    @Override
    public boolean canUseWriteApi() {
        return false;
    }
}
