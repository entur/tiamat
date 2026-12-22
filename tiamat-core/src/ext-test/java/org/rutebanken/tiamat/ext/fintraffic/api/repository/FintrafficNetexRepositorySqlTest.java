package org.rutebanken.tiamat.ext.fintraffic.api.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.rutebanken.tiamat.ext.fintraffic.api.model.FintrafficReadApiSearchKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Regression guard. A request without entityTypes must send the same SQL text as before the entityTypes
 * parameter existed. The expected texts below are the texts that the code built on entur/master.
 */
class FintrafficNetexRepositorySqlTest {

    private static final String SELECT = """
            SELECT type, xml
            FROM ext_fintraffic_netex_entity
            WHERE status IN ('STALE', 'CURRENT') AND type IN (
                'ScheduledStopPoint',
                'PassengerStopAssignment',
                'TopographicPlace',
                'FareZone',
                'StopPlace',
                'Parking'
            )
         """;

    private static final String ORDER_BY = """
        ORDER BY
            CASE type
                WHEN 'ScheduledStopPoint' THEN 1
                WHEN 'PassengerStopAssignment' THEN 2
                WHEN 'TopographicPlace' THEN 3
                WHEN 'StopPlace' THEN 4
                WHEN 'Parking' THEN 5
                WHEN 'FareZone' THEN 6
                ELSE 7
            END,
            id
        """;

    @SuppressWarnings("unchecked")
    private String sentSql(FintrafficReadApiSearchKey key) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new FintrafficNetexRepository(jdbc, new ObjectMapper()).streamStopPlaces(key, Set.of());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForStream(sql.capture(), any(RowMapper.class), any(Object[].class));
        return sql.getValue();
    }

    @Test
    void noFilterKeepsTheSqlText() {
        assertEquals(SELECT + ORDER_BY, sentSql(new FintrafficReadApiSearchKey(null, null, null)));
    }

    @Test
    void allFiltersKeepTheSqlText() {
        String expected = SELECT
                + " AND (type IN ('TopographicPlace', 'FareZone') OR ("
                + "search_key->'transportModes' ??| ?::text[]"
                + " AND search_key->'areaCodes' ??| ?::text[]"
                + " AND search_key->'municipalityCodes' ??| ?::text[]))"
                + ORDER_BY;

        assertEquals(expected, sentSql(new FintrafficReadApiSearchKey(
                new String[]{"bus"}, new String[]{"HSL"}, new String[]{"091"})));
    }
}
