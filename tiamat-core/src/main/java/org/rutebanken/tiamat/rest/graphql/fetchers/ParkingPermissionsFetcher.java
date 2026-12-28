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
 * It reads the latest version of the parking and its parent stop place.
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
        if (!(parent instanceof StopPlace parentStopPlace)) {
            return new EntityPermissions.Builder().build();
        }

        boolean parentEditable = authorizationService.canEditEntity(parentStopPlace);
        return new EntityPermissions.Builder()
                .canEdit(parentEditable || authorizationService.canEditParking(parking, parentStopPlace))
                .canDelete(parentEditable || authorizationService.canDeleteParking(parking, parentStopPlace))
                .build();
    }
}
