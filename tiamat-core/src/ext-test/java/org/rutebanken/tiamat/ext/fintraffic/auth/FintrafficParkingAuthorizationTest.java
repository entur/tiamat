package org.rutebanken.tiamat.ext.fintraffic.auth;

import graphql.schema.DataFetchingEnvironment;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.rutebanken.tiamat.exporter.params.TopographicPlaceSearch;
import org.rutebanken.tiamat.model.Parking;
import org.rutebanken.tiamat.model.PrivateCodeStructure;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.model.TopographicPlace;
import org.rutebanken.tiamat.model.TopographicPlaceTypeEnumeration;
import org.rutebanken.tiamat.model.VehicleModeEnumeration;
import org.rutebanken.tiamat.model.authorization.EntityPermissions;
import org.rutebanken.tiamat.repository.ParkingRepository;
import org.rutebanken.tiamat.repository.TopographicPlaceRepository;
import org.rutebanken.tiamat.repository.reference.ReferenceResolver;
import org.rutebanken.tiamat.rest.graphql.fetchers.ParkingPermissionsFetcher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Parking rules of the entity checks in {@link FintrafficAuthorizationService}.
 * The municipality "091" covers the square from (2,2) to (3,3).
 */
class FintrafficParkingAuthorizationTest {

    private static final GeometryFactory FACTORY = new GeometryFactory();

    private static final Point IN_AREA = point(2.5, 2.5);
    private static final Point OUT_OF_AREA = point(0.5, 0.5);

    private static Point point(double x, double y) {
        return FACTORY.createPoint(new Coordinate(x, y));
    }

    private static Parking parking(Point centroid) {
        Parking parking = new Parking();
        parking.setNetexId("FSR:Parking:1");
        parking.setCentroid(centroid);
        return parking;
    }

    private static StopPlace stopPlace(Point centroid) {
        StopPlace stopPlace = new StopPlace();
        stopPlace.setNetexId("FSR:StopPlace:1");
        stopPlace.setTransportMode(VehicleModeEnumeration.BUS);
        stopPlace.setCentroid(centroid);
        return stopPlace;
    }

    /**
     * @param stopPlaceManage    the user holds StopPlace:BUS:manage
     * @param parkingManage      the user holds Parking:{all}:manage
     * @param parkingAdminister  the user holds Parking:{all}:administer
     */
    private static FintrafficAuthorizationService service(boolean stopPlaceManage,
                                                          boolean parkingManage,
                                                          boolean parkingAdminister) {
        return service(stopPlaceManage, parkingManage, parkingAdminister, false);
    }

    /**
     * An administrator holds {entities}:{all}:administer, which cascades to every narrower permission.
     */
    private static FintrafficAuthorizationService administrator() {
        return service(false, true, true, true);
    }

    private static FintrafficAuthorizationService service(boolean stopPlaceManage,
                                                          boolean parkingManage,
                                                          boolean parkingAdminister,
                                                          boolean entitiesAdminister) {
        TopographicPlaceRepository repository = mock(TopographicPlaceRepository.class);
        TrivoreAuthorizations authorizations = mock(TrivoreAuthorizations.class);

        TopographicPlace municipality = new TopographicPlace();
        LinearRing ring = FACTORY.createLinearRing(new Coordinate[]{
                new Coordinate(2, 2), new Coordinate(3, 2), new Coordinate(3, 3),
                new Coordinate(2, 3), new Coordinate(2, 2)});
        municipality.setMultiSurface(new MultiPolygon(new Polygon[]{new Polygon(ring, null, FACTORY)}, FACTORY));
        municipality.setTopographicPlaceType(TopographicPlaceTypeEnumeration.MUNICIPALITY);
        municipality.setPrivateCode(new PrivateCodeStructure("091", "type"));
        when(repository.findTopographicPlace(any(TopographicPlaceSearch.class))).thenReturn(List.of(municipality));
        when(authorizations.getAccessibleMunicipalityCodes()).thenReturn(Set.of("091"));
        when(authorizations.getAccessibleCodespaces()).thenReturn(Set.of());

        when(authorizations.hasAccess(eq("StopPlace"), eq("BUS"), eq(TrivorePermission.MANAGE), anyBoolean()))
                .thenReturn(stopPlaceManage);
        when(authorizations.hasAccess(eq("Parking"), eq("{all}"), eq(TrivorePermission.MANAGE), anyBoolean()))
                .thenReturn(parkingManage);
        when(authorizations.hasAccess(eq("Parking"), eq("{all}"), eq(TrivorePermission.ADMINISTER), anyBoolean()))
                .thenReturn(parkingAdminister);

        when(authorizations.hasAccess(eq("{entities}"), eq("{all}"), eq(TrivorePermission.ADMINISTER)))
                .thenReturn(entitiesAdminister);
        when(authorizations.hasAccess(eq("{entities}"), eq("{all}"), eq(TrivorePermission.ADMINISTER), anyBoolean()))
                .thenReturn(entitiesAdminister);

        return new FintrafficAuthorizationService(authorizations, repository, false, true, false);
    }

    private static Parking parkingWithParentRef(Point centroid) {
        Parking parking = parking(centroid);
        parking.setParentSiteRef(new org.rutebanken.tiamat.model.SiteRefStructure("FSR:StopPlace:1"));
        return parking;
    }

    @Test
    void entityCheckDeniesParkingWithoutCentroidEvenWithParentRef() {
        assertThat(parkAndRideEditor().canEditEntity(parkingWithParentRef(null)), equalTo(false));
    }

    @Test
    void entityCheckAllowsParkingWithoutCentroidForAdministrator() {
        assertThat(administrator().canEditEntity(parkingWithParentRef(null)), equalTo(true));
    }

    @Test
    void entityCheckStillAllowsParkingInArea() {
        assertThat(parkAndRideEditor().canEditEntity(parkingWithParentRef(IN_AREA)), equalTo(true));
        assertThat(parkAndRideEditor().canEditEntity(parkingWithParentRef(OUT_OF_AREA)), equalTo(false));
    }

    @Test
    void deleteNeedsManageAndAreaOnEveryVersionForParkAndRideEditor() {
        FintrafficAuthorizationService service = parkAndRideEditor();

        assertDoesNotThrow(() -> service.verifyCanEditEntities(List.of(parking(IN_AREA))));
        assertThrows(AccessDeniedException.class, () -> service.verifyCanEditEntities(List.of(parking(OUT_OF_AREA))));
        assertThrows(AccessDeniedException.class, () -> service.verifyCanEditEntities(List.of(parking(null))));
    }

    @Test
    void deleteIsDeniedWhenAnOlderParkingVersionLiesOutsideTheArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();
        Parking older = parking(OUT_OF_AREA);
        older.setVersion(1L);
        Parking latest = parking(IN_AREA);
        latest.setVersion(2L);

        assertThat(service.canEditEntity(latest), equalTo(true));
        assertThrows(AccessDeniedException.class, () -> service.verifyCanEditEntities(List.of(older, latest)));
    }

    @Test
    void administerAloneDoesNotAllowParkingOutOfAreaWhenNotAdministrator() {
        assertThat(service(false, false, true).canEditEntity(parking(OUT_OF_AREA)), equalTo(false));
    }

    @Test
    void administratorEditsParkingWithoutCentroidButNeedsTheAreaOtherwise() {
        FintrafficAuthorizationService service = administrator();

        assertThat(service.canEditEntity(parking(null)), equalTo(true));
        assertThat(service.canEditEntity(parking(IN_AREA)), equalTo(true));
        assertThat(service.canEditEntity(parking(OUT_OF_AREA)), equalTo(false));
    }

    @Test
    void deleteEntityLeavesStopPlaceRuleUnchanged() {
        FintrafficAuthorizationService service = service(false, false, false);

        assertThat(service.canDeleteEntity(stopPlace(OUT_OF_AREA)), equalTo(false));
    }

    @Test
    void permissionsFieldDeniesDeleteWhenAnOlderVersionLiesOutsideTheArea() {
        Parking older = parkingWithParentRef(OUT_OF_AREA);
        older.setVersion(1L);
        Parking latest = parkingWithParentRef(IN_AREA);
        latest.setVersion(2L);

        EntityPermissions permissions = permissionsOf(parkAndRideEditor(), older, latest);

        assertThat(permissions.isCanEdit(), equalTo(true));
        assertThat(permissions.isCanDelete(), equalTo(false));
    }

    @Test
    void permissionsFieldAllowsDeleteWhenEveryVersionLiesInsideTheArea() {
        Parking older = parkingWithParentRef(point(2.2, 2.2));
        older.setVersion(1L);
        Parking latest = parkingWithParentRef(IN_AREA);
        latest.setVersion(2L);

        EntityPermissions permissions = permissionsOf(parkAndRideEditor(), older, latest);

        assertThat(permissions.isCanEdit(), equalTo(true));
        assertThat(permissions.isCanDelete(), equalTo(true));
    }

    private static EntityPermissions permissionsOf(FintrafficAuthorizationService service,
                                                   Parking older,
                                                   Parking latest) {
        ParkingRepository parkingRepository = mock(ParkingRepository.class);
        when(parkingRepository.findFirstByNetexIdOrderByVersionDesc("FSR:Parking:1")).thenReturn(latest);
        when(parkingRepository.findByNetexId("FSR:Parking:1")).thenReturn(List.of(older, latest));
        ReferenceResolver referenceResolver = mock(ReferenceResolver.class);
        doReturn(new StopPlace()).when(referenceResolver).resolve(any());

        ParkingPermissionsFetcher fetcher = new ParkingPermissionsFetcher();
        ReflectionTestUtils.setField(fetcher, "parkingRepository", parkingRepository);
        ReflectionTestUtils.setField(fetcher, "referenceResolver", referenceResolver);
        ReflectionTestUtils.setField(fetcher, "authorizationService", service);

        DataFetchingEnvironment environment = mock(DataFetchingEnvironment.class);
        when(environment.getSource()).thenReturn(latest);
        return fetcher.get(environment);
    }

    private static FintrafficAuthorizationService parkAndRideEditor() {
        return service(false, true, false);
    }

    private static FintrafficAuthorizationService stopPlaceEditor() {
        return service(true, false, false);
    }

    @Test
    void parkAndRideEditorEditsParkingInArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();
        Parking parking = parking(IN_AREA);

        assertThat(service.canEditEntity(parking), equalTo(true));
        assertDoesNotThrow(() -> service.verifyCanEditEntities(List.of(parking)));
    }

    @Test
    void parkAndRideEditorCreatesParkingInArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();
        Parking newParking = new Parking();
        newParking.setCentroid(IN_AREA);

        assertThat(service.canEditEntity(newParking), equalTo(true));
    }

    @Test
    void parkAndRideEditorCannotEditParkingOutOfArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();
        Parking parking = parking(OUT_OF_AREA);

        assertThat(service.canEditEntity(parking), equalTo(false));
        assertThrows(AccessDeniedException.class, () -> service.verifyCanEditEntities(List.of(parking)));
    }

    @Test
    void parkAndRideEditorMovesParkingWithinArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();

        assertThat(service.canEditEntity(parking(point(2.2, 2.2))), equalTo(true));
        assertThat(service.canEditEntity(parking(point(2.8, 2.8))), equalTo(true));
    }

    @Test
    void parkAndRideEditorCannotMoveParkingOutOfArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();

        assertThat(service.canEditEntity(parking(OUT_OF_AREA)), equalTo(false));
    }

    @Test
    void parkAndRideEditorIsDeniedParkingWithoutCentroid() {
        Parking parking = parkingWithParentRef(null);
        FintrafficAuthorizationService parkAndRide = parkAndRideEditor();

        assertThat(parkAndRide.canEditEntity(parking), equalTo(false));
        assertThrows(AccessDeniedException.class, () -> parkAndRide.verifyCanEditEntities(List.of(parking)));
    }

    @Test
    void stopPlaceEditorWithoutParkingRightsIsDeniedOnParking() {
        FintrafficAuthorizationService service = stopPlaceEditor();
        Parking parking = parkingWithParentRef(IN_AREA);

        assertThat(service.canEditEntity(stopPlace(IN_AREA)), equalTo(true));
        assertThat(service.canEditEntity(parking), equalTo(false));
        assertThrows(AccessDeniedException.class, () -> service.verifyCanEditEntities(List.of(parking)));
    }

    @Test
    void parkAndRideEditorCannotEditStopPlace() {
        FintrafficAuthorizationService service = parkAndRideEditor();

        assertThat(service.canEditEntity(stopPlace(IN_AREA)), equalTo(false));
    }

    @Test
    void userWithoutParkingPermissionCannotEditParking() {
        FintrafficAuthorizationService service = service(false, false, false);

        assertThat(service.canEditEntity(parking(IN_AREA)), equalTo(false));
    }

    @Test
    void parkingInAreaIsAllowedWhenParentStopPlaceIsOutsideArea() {
        FintrafficAuthorizationService service = parkAndRideEditor();
        Parking parking = parkingWithParentRef(IN_AREA);

        assertThat(service.canEditEntity(stopPlace(OUT_OF_AREA)), equalTo(false));
        assertThat(service.canEditEntity(parking), equalTo(true));
    }
}
