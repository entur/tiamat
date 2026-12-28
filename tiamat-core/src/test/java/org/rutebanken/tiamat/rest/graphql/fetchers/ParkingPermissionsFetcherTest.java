package org.rutebanken.tiamat.rest.graphql.fetchers;

import graphql.schema.DataFetchingEnvironment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rutebanken.tiamat.auth.AuthorizationService;
import org.rutebanken.tiamat.model.EntityStructure;
import org.rutebanken.tiamat.model.Parking;
import org.rutebanken.tiamat.model.SiteRefStructure;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.model.authorization.EntityPermissions;
import org.rutebanken.tiamat.repository.ParkingRepository;
import org.rutebanken.tiamat.repository.reference.ReferenceResolver;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ParkingPermissionsFetcherTest {

    private static final String PARKING_ID = "NSR:Parking:1";

    private AuthorizationService authorizationService;
    private ParkingPermissionsFetcher fetcher;
    private ReferenceResolver referenceResolver;
    private ParkingRepository parkingRepository;
    private DataFetchingEnvironment environment;
    private StopPlace parent;
    private Parking parking;

    @BeforeEach
    void setUp() {
        authorizationService = mock(AuthorizationService.class);
        parkingRepository = mock(ParkingRepository.class);
        referenceResolver = mock(ReferenceResolver.class);

        fetcher = new ParkingPermissionsFetcher();
        ReflectionTestUtils.setField(fetcher, "parkingRepository", parkingRepository);
        ReflectionTestUtils.setField(fetcher, "referenceResolver", referenceResolver);
        ReflectionTestUtils.setField(fetcher, "authorizationService", authorizationService);

        parent = new StopPlace();
        parent.setNetexId("NSR:StopPlace:1");
        parking = new Parking();
        parking.setNetexId(PARKING_ID);
        parking.setParentSiteRef(new SiteRefStructure(parent.getNetexId()));
        when(parkingRepository.findFirstByNetexIdOrderByVersionDesc(PARKING_ID)).thenReturn(parking);
        doReturn(parent).when(referenceResolver).resolve(any());

        environment = mock(DataFetchingEnvironment.class);
        when(environment.getSource()).thenReturn(parking);
    }

    @Test
    void parkingRightsGiveEditAndDeleteWithoutParentRights() {
        when(authorizationService.canEditEntity(parking)).thenReturn(true);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isTrue();
        assertThat(permissions.isCanDelete()).isTrue();
    }

    @Test
    void canDeleteFollowsCanEditAndIgnoresCanDeleteEntity() {
        when(authorizationService.canEditEntity(parking)).thenReturn(true);
        when(authorizationService.canDeleteEntity(parking)).thenReturn(false);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanDelete()).isTrue();
    }

    @Test
    void noRightsGiveNeitherEditNorDelete() {
        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isFalse();
        assertThat(permissions.isCanDelete()).isFalse();
    }

    @Test
    void editDeniedGivesNoDeleteEvenWhenDeleteIsAllowed() {
        when(authorizationService.canEditEntity(parking)).thenReturn(false);
        when(authorizationService.canDeleteEntity(parking)).thenReturn(true);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isFalse();
        assertThat(permissions.isCanDelete()).isFalse();
    }

    @Test
    void parkingDenialWinsOverEditableParent() {
        when(authorizationService.canEditEntity(parent)).thenReturn(true);
        when(authorizationService.canEditEntity(parking)).thenReturn(false);
        when(authorizationService.canDeleteEntity(parking)).thenReturn(false);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isFalse();
        assertThat(permissions.isCanDelete()).isFalse();
    }

    @Test
    void olderVersionFailingEditCheckGivesNoDeleteButKeepsEdit() {
        Parking olderVersion = new Parking();
        olderVersion.setNetexId(PARKING_ID);
        olderVersion.setVersion(1L);
        parking.setVersion(2L);
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(olderVersion, parking));
        when(authorizationService.canEditEntity(parking)).thenReturn(true);
        when(authorizationService.canEditEntity(olderVersion)).thenReturn(false);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isTrue();
        assertThat(permissions.isCanDelete()).isFalse();
    }

    @Test
    void everyVersionPassingEditCheckGivesDelete() {
        Parking olderVersion = new Parking();
        olderVersion.setNetexId(PARKING_ID);
        olderVersion.setVersion(1L);
        parking.setVersion(2L);
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(olderVersion, parking));
        when(authorizationService.canEditEntity(parking)).thenReturn(true);
        when(authorizationService.canEditEntity(olderVersion)).thenReturn(true);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isTrue();
        assertThat(permissions.isCanDelete()).isTrue();
    }

    @Test
    void parkingWithoutParentStopPlaceGetsNoPermissions() {
        doReturn(null).when(referenceResolver).resolve(any());
        when(authorizationService.canEditEntity(any(EntityStructure.class))).thenReturn(true);

        EntityPermissions permissions = fetcher.get(environment);

        assertThat(permissions.isCanEdit()).isFalse();
        assertThat(permissions.isCanDelete()).isFalse();
    }
}
