package org.rutebanken.tiamat.service.parking;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rutebanken.tiamat.auth.AuthorizationService;
import org.rutebanken.tiamat.auth.UsernameFetcher;
import org.rutebanken.tiamat.changelog.EntityChangedListener;
import org.rutebanken.tiamat.diff.TiamatObjectDiffer;
import org.rutebanken.tiamat.model.EntityStructure;
import org.rutebanken.tiamat.model.Parking;
import org.rutebanken.tiamat.model.SiteRefStructure;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.repository.ParkingRepository;
import org.rutebanken.tiamat.repository.reference.ReferenceResolver;
import org.rutebanken.tiamat.service.metrics.PrometheusMetricsService;
import org.rutebanken.tiamat.versioning.VersionIncrementor;
import org.rutebanken.tiamat.versioning.save.ParkingVersionedSaverService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests that saving and deleting a parking authorize the parking itself, and not its parent stop place.
 * The authorization service is a mock, so each test decides which entity the user may edit or delete.
 */
class ParkingAuthorizationTest {

    private static final String STOP_PLACE_ID = "NSR:StopPlace:1";
    private static final String PARKING_ID = "NSR:Parking:1";

    private AuthorizationService authorizationService;
    private ParkingRepository parkingRepository;
    private ParkingVersionedSaverService saver;
    private ParkingDeleter deleter;
    private StopPlace parent;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();

        authorizationService = mock(AuthorizationService.class);
        parkingRepository = mock(ParkingRepository.class);
        ReferenceResolver referenceResolver = mock(ReferenceResolver.class);
        UsernameFetcher usernameFetcher = mock(UsernameFetcher.class);

        parent = new StopPlace();
        parent.setNetexId(STOP_PLACE_ID);
        doReturn(parent).when(referenceResolver).resolve(any());
        when(parkingRepository.save(any(Parking.class))).thenAnswer(returnsFirstArg());

        saver = new ParkingVersionedSaverService();
        ReflectionTestUtils.setField(saver, "parkingRepository", parkingRepository);
        ReflectionTestUtils.setField(saver, "usernameFetcher", usernameFetcher);
        ReflectionTestUtils.setField(saver, "referenceResolver", referenceResolver);
        ReflectionTestUtils.setField(saver, "versionIncrementor", mock(VersionIncrementor.class));
        ReflectionTestUtils.setField(saver, "prometheusMetricsService", mock(PrometheusMetricsService.class));
        ReflectionTestUtils.setField(saver, "authorizationService", authorizationService);
        ReflectionTestUtils.setField(saver, "entityChangedListener", mock(EntityChangedListener.class));
        ReflectionTestUtils.setField(saver, "tiamatObjectDiffer", mock(TiamatObjectDiffer.class));

        deleter = new ParkingDeleter(parkingRepository, mock(EntityChangedListener.class),
                authorizationService, usernameFetcher, referenceResolver);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    private Parking parking(long version) {
        Parking parking = new Parking();
        parking.setNetexId(PARKING_ID);
        parking.setVersion(version);
        parking.setParentSiteRef(new SiteRefStructure(STOP_PLACE_ID));
        return parking;
    }

    private static boolean holdsParking(Collection<? extends EntityStructure> entities) {
        return entities.stream().anyMatch(Parking.class::isInstance);
    }

    private static boolean holdsStopPlace(Collection<? extends EntityStructure> entities) {
        return entities.stream().anyMatch(StopPlace.class::isInstance);
    }

    private void denyEditOnParking() {
        doThrow(new AccessDeniedException("no rights on the parking"))
                .when(authorizationService).verifyCanEditEntities(argThat(ParkingAuthorizationTest::holdsParking));
    }

    private void denyEditOnParent() {
        doThrow(new AccessDeniedException("no rights on the parent stop place"))
                .when(authorizationService).verifyCanEditEntities(argThat(ParkingAuthorizationTest::holdsStopPlace));
    }

    // Regression guard: a user with rights on the parking and on the parent behaves as before.

    @Test
    void userWithParkingAndParentRights_savesNewParking() {
        Parking saved = saver.saveNewVersion(parking(1L));

        assertThat(saved.getNetexId()).isEqualTo(PARKING_ID);
    }

    @Test
    void userWithParkingAndParentRights_deletesParking() {
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(parking(1L)));

        assertThat(deleter.deleteParking(PARKING_ID)).isTrue();
    }

    // The parking decides, not the parent.

    @Test
    void parkingAllowedAndParentDenied_newParkingIsSaved() {
        denyEditOnParent();

        Parking saved = saver.saveNewVersion(parking(1L));

        assertThat(saved.getNetexId()).isEqualTo(PARKING_ID);
        verify(authorizationService).verifyCanEditEntities(List.of(saved));
    }

    @Test
    void parkingAllowedAndParentDenied_existingParkingIsSaved() {
        denyEditOnParent();
        when(parkingRepository.findFirstByNetexIdOrderByVersionDesc(PARKING_ID)).thenReturn(parking(1L));

        Parking saved = saver.saveNewVersion(parking(1L));

        assertThat(saved.getNetexId()).isEqualTo(PARKING_ID);
    }

    @Test
    void parkingDeniedAndParentAllowed_newParkingIsRefused() {
        denyEditOnParking();

        assertThatThrownBy(() -> saver.saveNewVersion(parking(1L)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void existingParkingDenied_saveIsRefusedEvenWhenNewParkingIsAllowed() {
        Parking existing = parking(1L);
        when(parkingRepository.findFirstByNetexIdOrderByVersionDesc(PARKING_ID)).thenReturn(existing);
        doThrow(new AccessDeniedException("no rights on the existing parking"))
                .when(authorizationService).verifyCanEditEntities(List.of(existing));

        assertThatThrownBy(() -> saver.saveNewVersion(parking(2L)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void parentThatIsNotResolvable_saveIsRefusedBeforeAuthorization() {
        ReferenceResolver unresolved = mock(ReferenceResolver.class);
        ReflectionTestUtils.setField(saver, "referenceResolver", unresolved);

        assertThatThrownBy(() -> saver.saveNewVersion(parking(1L)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(authorizationService, never()).verifyCanEditEntities(any());
    }

    @Test
    void parkingEditAllowedAndParentDenied_parkingIsDeleted() {
        denyEditOnParent();
        Parking existing = parking(1L);
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(existing));

        assertThat(deleter.deleteParking(PARKING_ID)).isTrue();

        verify(authorizationService).verifyCanEditEntities(List.of(existing));
    }

    @Test
    void parkingEditDenied_deleteIsRefused() {
        denyEditOnParking();
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(parking(1L)));

        assertThatThrownBy(() -> deleter.deleteParking(PARKING_ID))
                .isInstanceOf(AccessDeniedException.class);
        verify(parkingRepository, never()).deleteAll(any());
    }

    @Test
    void delete_checksTheEditPermissionAndNotTheDeletePermission() {
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(parking(1L)));

        deleter.deleteParking(PARKING_ID);

        verify(authorizationService, never()).verifyCanDeleteEntities(any());
    }

    @Test
    void delete_checksEveryVersion() {
        Parking first = parking(1L);
        Parking latest = parking(2L);
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(first, latest));

        deleter.deleteParking(PARKING_ID);

        verify(authorizationService).verifyCanEditEntities(List.of(first, latest));
    }

    @Test
    void delete_isRefusedWhenAnOlderVersionIsDenied() {
        Parking first = parking(1L);
        Parking latest = parking(2L);
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(first, latest));
        doThrow(new AccessDeniedException("no rights on an older version"))
                .when(authorizationService).verifyCanEditEntities(argThat(entities -> entities.contains(first)));

        assertThatThrownBy(() -> deleter.deleteParking(PARKING_ID))
                .isInstanceOf(AccessDeniedException.class);
        verify(parkingRepository, never()).deleteAll(any());
    }
}
