package org.rutebanken.tiamat.service.parking;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.rutebanken.tiamat.auth.AuthorizationService;
import org.rutebanken.tiamat.auth.UsernameFetcher;
import org.rutebanken.tiamat.changelog.EntityChangedListener;
import org.rutebanken.tiamat.diff.TiamatObjectDiffer;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Tests that saving and deleting a parking go through the parking hooks of
 * {@link AuthorizationService}, and that the default hooks keep the parent stop place rule.
 * The authorization service is a mock that runs the real default methods and answers the
 * abstract methods with default values.
 */
class ParkingAuthorizationHookTest {

    private static final String STOP_PLACE_ID = "NSR:StopPlace:1";
    private static final String PARKING_ID = "NSR:Parking:1";

    private final Answer<Object> realDefaultMethods = invocation -> invocation.getMethod().isDefault()
            ? invocation.callRealMethod()
            : org.mockito.Answers.RETURNS_DEFAULTS.answer(invocation);

    private AuthorizationService authorizationService;
    private ParkingRepository parkingRepository;
    private ParkingVersionedSaverService saver;
    private ParkingDeleter deleter;
    private StopPlace parent;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();

        authorizationService = mock(AuthorizationService.class, withSettings().defaultAnswer(realDefaultMethods));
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

    private Parking parking() {
        Parking parking = new Parking();
        parking.setNetexId(PARKING_ID);
        parking.setVersion(1L);
        parking.setParentSiteRef(new SiteRefStructure(STOP_PLACE_ID));
        return parking;
    }

    private void denyParentRights() {
        doThrow(new AccessDeniedException("no rights on the parent stop place"))
                .when(authorizationService).verifyCanEditEntities(any());
    }

    // Regression guard: green before and after the hook exists.

    @Test
    void defaultHooks_saveRequiresEditRightsOnParent() {
        saver.saveNewVersion(parking());

        verify(authorizationService).verifyCanEditEntities(List.of(parent));
    }

    @Test
    void defaultHooks_saveIsRefusedWithoutRightsOnParent() {
        denyParentRights();

        assertThatThrownBy(() -> saver.saveNewVersion(parking()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void defaultHooks_deleteRequiresEditRightsOnParent() {
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(parking()));

        assertThat(deleter.deleteParking(PARKING_ID)).isTrue();

        verify(authorizationService).verifyCanEditEntities(List.of(parent));
    }

    @Test
    void defaultHooks_deleteIsRefusedWithoutRightsOnParent() {
        denyParentRights();
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(parking()));

        assertThatThrownBy(() -> deleter.deleteParking(PARKING_ID))
                .isInstanceOf(AccessDeniedException.class);
    }

    // The hook decides: a service that allows the parking and denies the parent.

    @Test
    void overriddenHooks_newParkingIsSavedWithoutRightsOnParent() {
        denyParentRights();
        doNothing().when(authorizationService).verifyCanEditParking(any(), any());

        Parking saved = saver.saveNewVersion(parking());

        assertThat(saved.getNetexId()).isEqualTo(PARKING_ID);
        verify(authorizationService).verifyCanEditParking(saved, parent);
    }

    @Test
    void overriddenHooks_existingParkingIsSavedWithoutRightsOnParent() {
        denyParentRights();
        doNothing().when(authorizationService).verifyCanEditParking(any(), any());
        when(parkingRepository.findFirstByNetexIdOrderByVersionDesc(PARKING_ID)).thenReturn(parking());

        assertThatCode(() -> saver.saveNewVersion(parking())).doesNotThrowAnyException();
    }

    @Test
    void overriddenHooks_parkingIsDeletedWithoutRightsOnParent() {
        denyParentRights();
        doNothing().when(authorizationService).verifyCanDeleteParking(any(), any());
        Parking existing = parking();
        when(parkingRepository.findByNetexId(PARKING_ID)).thenReturn(List.of(existing));

        assertThat(deleter.deleteParking(PARKING_ID)).isTrue();

        verify(authorizationService).verifyCanDeleteParking(existing, parent);
    }

    @Test
    void overriddenHooks_hookCanRefuseWhenParentIsEditable() {
        doThrow(new AccessDeniedException("no rights on the parking"))
                .when(authorizationService).verifyCanEditParking(any(), any());

        assertThatThrownBy(() -> saver.saveNewVersion(parking()))
                .isInstanceOf(AccessDeniedException.class);
    }
}
