package org.rutebanken.tiamat.ext.fintraffic.api.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.api.migration.Context;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.rutebanken.tiamat.TiamatIntegrationTest;
import org.rutebanken.tiamat.ext.fintraffic.api.model.FintrafficReadApiSearchKey;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityOutRecord;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityType;
import org.rutebanken.tiamat.ext.fintraffic.db.migration.V2__CreateExtFintrafficNetexEntityTable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs {@link FintrafficNetexRepository#streamStopPlaces} against a real PostgreSQL database,
 * because the {@code ?|} operator, the recursive query and {@code unnest} need one.
 * Integration tests do not run ext migrations, so the test creates the table itself.
 */
public class FintrafficNetexRepositoryStreamTest extends TiamatIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate jdbc;
    private FintrafficNetexRepository repository;

    @Before
    public void createExtTable() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            Context context = mock(Context.class);
            when(context.getConnection()).thenReturn(connection);
            new V2__CreateExtFintrafficNetexEntityTable().migrate(context);
        }
        jdbc = new JdbcTemplate(dataSource);
        repository = new FintrafficNetexRepository(jdbc, new ObjectMapper());
        insertFixture();
    }

    @After
    public void dropExtTable() {
        jdbc.execute("DROP TABLE IF EXISTS ext_fintraffic_netex_entity");
    }

    private void insert(String id, String type, String status, String parentRefs, String searchKey) {
        jdbc.update("""
                        INSERT INTO ext_fintraffic_netex_entity
                            (id, type, search_key, xml, version, changed, status, parent_refs)
                        VALUES (?, ?, ?::jsonb, ?, 1, 1, ?, string_to_array(?, ','))
                        """,
                id, type, searchKey, "<" + type + " id=\"" + id + "\"/>", status, parentRefs);
    }

    private static String key(String mode, String area, String municipality) {
        return "{\"transportModes\":[\"" + mode + "\"],\"areaCodes\":[\"" + area
                + "\"],\"municipalityCodes\":[\"" + municipality + "\"]}";
    }

    private void insertFixture() {
        String none = "{}";
        // S1 with parking P1: municipality 091, area HSL, bus
        insert("S1", "StopPlace", "CURRENT", "", key("bus", "HSL", "091"));
        insert("P1", "Parking", "CURRENT", "S1", key("bus", "HSL", "091"));
        // S2 has no parking
        insert("S2", "StopPlace", "CURRENT", "", key("bus", "HSL", "091"));
        // C3 is a child of S3 and has parking P3: municipality 049, area HSL, rail
        insert("S3", "StopPlace", "CURRENT", "", key("rail", "HSL", "049"));
        insert("C3", "StopPlace", "CURRENT", "S3", key("rail", "HSL", "049"));
        insert("P3", "Parking", "CURRENT", "C3", key("rail", "HSL", "049"));
        // P4 has no parent
        insert("P4", "Parking", "CURRENT", "", none);
        // P5 has a deleted parent
        insert("S5", "StopPlace", "DELETED", "", key("bus", "HSL", "091"));
        insert("P5", "Parking", "CURRENT", "S5", key("bus", "HSL", "091"));
        // P6 is deleted
        insert("P6", "Parking", "DELETED", "S1", key("bus", "HSL", "091"));
        // P7 and S7 are STALE, which counts as live
        insert("S7", "StopPlace", "STALE", "", key("bus", "TKL", "092"));
        insert("P7", "Parking", "STALE", "S7", key("bus", "TKL", "092"));
        // reference data
        insert("T1", "TopographicPlace", "CURRENT", "", none);
        insert("F1", "FareZone", "CURRENT", "", none);
        // stop-place-only entities of S1
        insert("SSP1", "ScheduledStopPoint", "CURRENT", "S1", key("bus", "HSL", "091"));
        insert("PSA1", "PassengerStopAssignment", "CURRENT", "S1", key("bus", "HSL", "091"));
        // S8 is a rail stop place in the same area as S3 and C3, with no parking.
        // SSP3 and PSA3 belong to S3 and match the same area and mode.
        insert("S8", "StopPlace", "CURRENT", "", key("rail", "HSL", "049"));
        insert("SSP3", "ScheduledStopPoint", "CURRENT", "S3", key("rail", "HSL", "049"));
        insert("PSA3", "PassengerStopAssignment", "CURRENT", "S3", key("rail", "HSL", "049"));
        // S9 has municipality 093. Its parking P9 still holds the old municipality 094,
        // as after a stop place edit before the update task runs.
        insert("S9", "StopPlace", "CURRENT", "", key("tram", "OTH", "093"));
        insert("P9", "Parking", "CURRENT", "S9", key("tram", "OTH", "094"));
        // C10 is a child of S10. The row of C10 holds the modes of both, and P10 copies only bus.
        insert("S10", "StopPlace", "CURRENT", "", key("bus", "OTH", "095"));
        insert("C10", "StopPlace", "CURRENT", "S10",
                "{\"transportModes\":[\"bus\",\"rail\"],\"areaCodes\":[\"OTH\"],\"municipalityCodes\":[\"095\"]}");
        insert("P10", "Parking", "CURRENT", "C10", key("bus", "OTH", "095"));
    }

    private List<ReadApiEntityOutRecord> stream(FintrafficReadApiSearchKey key, Set<ReadApiEntityType> types) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            try (Stream<ReadApiEntityOutRecord> rows = repository.streamStopPlaces(key, types)) {
                return rows.toList();
            }
        });
    }

    private static FintrafficReadApiSearchKey noFilter() {
        return new FintrafficReadApiSearchKey(null, null, null);
    }

    private static List<String> ids(List<ReadApiEntityOutRecord> rows) {
        return rows.stream().map(r -> r.type() + ":" + idOf(r)).toList();
    }

    private static String idOf(ReadApiEntityOutRecord row) {
        String xml = row.xml();
        int start = xml.indexOf("id=\"") + 4;
        return xml.substring(start, xml.indexOf('"', start));
    }

    @Test
    public void parkingReturnsParkingsParentsAncestorsAndReferenceData() {
        List<ReadApiEntityOutRecord> rows = stream(noFilter(), Set.of(ReadApiEntityType.Parking));

        assertThat(ids(rows), containsInAnyOrder(
                "TopographicPlace:T1", "FareZone:F1",
                "StopPlace:S1", "StopPlace:C3", "StopPlace:S3", "StopPlace:S7",
                "StopPlace:S9", "StopPlace:C10", "StopPlace:S10",
                "Parking:P1", "Parking:P3", "Parking:P7", "Parking:P9", "Parking:P10"));
    }

    /** The filter reads the stop place row, not the stale copy in the parking row. */
    @Test
    public void parkingFilterReadsTheParentStopPlaceRow() {
        List<ReadApiEntityOutRecord> current = stream(
                new FintrafficReadApiSearchKey(null, null, new String[]{"093"}),
                Set.of(ReadApiEntityType.Parking));
        assertThat(ids(current), containsInAnyOrder(
                "TopographicPlace:T1", "FareZone:F1", "StopPlace:S9", "Parking:P9"));

        List<ReadApiEntityOutRecord> old = stream(
                new FintrafficReadApiSearchKey(null, null, new String[]{"094"}),
                Set.of(ReadApiEntityType.Parking));
        assertThat(ids(old), containsInAnyOrder("TopographicPlace:T1", "FareZone:F1"));
    }

    /** The key of the child stop place row holds the merged modes, and the parking row does not. */
    @Test
    public void parkingFilterUsesTheMergedKeyOfTheChildStopPlace() {
        List<ReadApiEntityOutRecord> rows = stream(
                new FintrafficReadApiSearchKey(new String[]{"rail"}, new String[]{"OTH"}, null),
                Set.of(ReadApiEntityType.Parking));

        assertThat(ids(rows), containsInAnyOrder(
                "TopographicPlace:T1", "FareZone:F1", "StopPlace:C10", "StopPlace:S10", "Parking:P10"));
    }

    @Test
    public void parkingWithMunicipalityReturnsOnlyThatMunicipality() {
        List<ReadApiEntityOutRecord> rows = stream(
                new FintrafficReadApiSearchKey(null, null, new String[]{"091"}),
                Set.of(ReadApiEntityType.Parking));

        assertThat(ids(rows), containsInAnyOrder(
                "TopographicPlace:T1", "FareZone:F1", "StopPlace:S1", "Parking:P1"));
    }

    /**
     * S8, SSP3 and PSA3 match rail in area HSL but are no parking data. A filter-only query returns them.
     */
    @Test
    public void parkingCombinesFiltersWithAnd() {
        List<ReadApiEntityOutRecord> rows = stream(
                new FintrafficReadApiSearchKey(new String[]{"rail"}, new String[]{"HSL"}, null),
                Set.of(ReadApiEntityType.Parking));

        assertThat(ids(rows), containsInAnyOrder(
                "TopographicPlace:T1", "FareZone:F1", "StopPlace:C3", "StopPlace:S3", "Parking:P3"));
    }

    /**
     * Regression guard. A match of nothing looks the same with and without the filter, so this test
     * cannot fail without the change.
     */
    @Test
    public void parkingWithNoMatchReturnsOnlyReferenceData() {
        List<ReadApiEntityOutRecord> rows = stream(
                new FintrafficReadApiSearchKey(null, null, new String[]{"999"}),
                Set.of(ReadApiEntityType.Parking));

        assertThat(ids(rows), containsInAnyOrder("TopographicPlace:T1", "FareZone:F1"));
    }

    @Test
    public void parkingKeepsTheCollectionOrder() {
        List<String> types = stream(noFilter(), Set.of(ReadApiEntityType.Parking)).stream()
                .map(ReadApiEntityOutRecord::type)
                .distinct()
                .toList();

        assertThat(types, contains("TopographicPlace", "StopPlace", "Parking", "FareZone"));
    }

    @Test
    public void withoutEntityTypesReturnsEveryLiveEntityInCollectionOrder() {
        assertThat(ids(stream(noFilter(), Set.of())), contains(
                "ScheduledStopPoint:SSP1", "ScheduledStopPoint:SSP3",
                "PassengerStopAssignment:PSA1", "PassengerStopAssignment:PSA3",
                "TopographicPlace:T1",
                "StopPlace:C10", "StopPlace:C3", "StopPlace:S1", "StopPlace:S10", "StopPlace:S2", "StopPlace:S3",
                "StopPlace:S7", "StopPlace:S8", "StopPlace:S9",
                "Parking:P1", "Parking:P10", "Parking:P3", "Parking:P4", "Parking:P5", "Parking:P7", "Parking:P9",
                "FareZone:F1"));
    }

    @Test
    public void withoutEntityTypesAndWithMunicipalityKeepsTodaysFilter() {
        List<ReadApiEntityOutRecord> rows = stream(
                new FintrafficReadApiSearchKey(null, null, new String[]{"091"}), Set.of());

        assertThat(ids(rows), contains(
                "ScheduledStopPoint:SSP1",
                "PassengerStopAssignment:PSA1",
                "TopographicPlace:T1",
                "StopPlace:S1", "StopPlace:S2",
                "Parking:P1", "Parking:P5",
                "FareZone:F1"));
    }
}
