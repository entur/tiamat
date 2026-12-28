package org.rutebanken.tiamat.rest.graphql.fetchers;

import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import org.rutebanken.tiamat.auth.AuthorizationService;
import org.rutebanken.tiamat.model.DataManagedObjectStructure;
import org.rutebanken.tiamat.model.Parking;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.model.authorization.EntityPermissions;
import org.rutebanken.tiamat.repository.ParkingRepository;
import org.rutebanken.tiamat.repository.reference.ReferenceResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Resolves the {@code permissions} field of a parking.
 * It reads the latest version of the parking and checks that its parent is a stop place.
 * It asks the authorization service about the parking itself.
 * The delete permission needs the edit permission on every version of the parking.
 * The parking deleter runs the same check on every version.
 * The edit permission uses the latest version only.
 * A parking without a parent stop place gets no permissions.
 */
@Component
public class ParkingPermissionsFetcher implements DataFetcher<EntityPermissions> {

    @Autowired
    private ParkingRepository parkingRepository;

    @Autowired
    private ReferenceResolver referenceResolver;

    @Autowired
    private AuthorizationService authorizationService;

    @Override
    public EntityPermissions get(DataFetchingEnvironment environment) {
        if (!(environment.getSource() instanceof Parking source)) {
            throw new IllegalArgumentException("Source is not a parking: " + environment.getSource());
        }

        Parking parking = parkingRepository.findFirstByNetexIdOrderByVersionDesc(source.getNetexId());
        if (parking == null || parking.getParentSiteRef() == null) {
            return new EntityPermissions.Builder().build();
        }

        DataManagedObjectStructure parent = referenceResolver.resolve(parking.getParentSiteRef());
        if (!(parent instanceof StopPlace)) {
            return new EntityPermissions.Builder().build();
        }

        boolean canEdit = authorizationService.canEditEntity(parking);
        boolean canDelete = canEdit && canEditEveryVersion(parking.getNetexId());
        return new EntityPermissions.Builder()
                .canEdit(canEdit)
                .canDelete(canDelete)
                .build();
    }

    private boolean canEditEveryVersion(String netexId) {
        return parkingRepository.findByNetexId(netexId).stream()
                .allMatch(authorizationService::canEditEntity);
    }
}
