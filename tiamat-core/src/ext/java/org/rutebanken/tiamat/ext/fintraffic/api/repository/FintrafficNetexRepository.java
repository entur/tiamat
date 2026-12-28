package org.rutebanken.tiamat.ext.fintraffic.api.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityOutRecord;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityType;
import org.rutebanken.tiamat.ext.fintraffic.api.model.FintrafficReadApiSearchKey;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiSearchKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

public class FintrafficNetexRepository extends AbstractNetexRepository {

    public FintrafficNetexRepository(
            JdbcTemplate jdbc,
            ObjectMapper objectMapper) {
        super(jdbc, objectMapper);
    }

    /**
     * Streams the entities that match the given search key from the Read API cache table.
     * Returns a lazy {@link Stream} backed by an open JDBC {@link java.sql.ResultSet}. The caller must
     * consume the stream before the transaction commits. The caller must own the transaction. Closing the
     * transaction here would close the ResultSet before the caller consumes the stream.
     *
     * @param searchKey the filters of the request
     * @param entityTypes the requested entity types. An empty set selects every entity type.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Stream<ReadApiEntityOutRecord> streamStopPlaces(ReadApiSearchKey searchKey, Set<ReadApiEntityType> entityTypes) {
        boolean entitiesUnderStopPlace = entityTypes != null && !entityTypes.isEmpty();

        List<Object> params = new ArrayList<>();
        List<String> filters = new ArrayList<>();

        if (entitiesUnderStopPlace) {
            // The first ? of childEntitiesSelect, so it goes before the filter parameters.
            params.add(entityTypes.stream().map(ReadApiEntityType::name).toArray(String[]::new));
        }

        if (searchKey instanceof FintrafficReadApiSearchKey(String[] transportModes, String[] areaCodes, String[] municipalityCodes)) {
            if (transportModes != null && transportModes.length > 0) {
                filters.add("search_key->'transportModes' ??| ?::text[]");
                params.add(transportModes);
            }

            if (areaCodes != null && areaCodes.length > 0) {
                filters.add("search_key->'areaCodes' ??| ?::text[]");
                params.add(areaCodes);
            }

            if (municipalityCodes != null && municipalityCodes.length > 0) {
                filters.add("search_key->'municipalityCodes' ??| ?::text[]");
                params.add(municipalityCodes);
            }
        }

        // Two selects exist because they match rows in different ways. The child entities select follows
        // parent_refs to the stop places that a requested entity needs. The other select matches each row by its own search key.
        StringBuilder sql = new StringBuilder(entitiesUnderStopPlace ? childEntitiesSelect(filters) : allEntitiesSelect(filters));

        sql.append("""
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
        """);

        return jdbc.queryForStream(
                sql.toString(),
                (rs, rn) -> new ReadApiEntityOutRecord(rs.getString("type"), rs.getString("xml")),
                params.toArray()
        );
    }

    /**
     * Builds the select that returns every live entity type, and keeps a row when its own search key matches the filters.
     */
    private static String allEntitiesSelect(List<String> filters) {
        String select = """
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

        if (filters.isEmpty()) {
            return select;
        }

        // TopographicPlace and FareZone are always included regardless of search filters
        // because they provide reference data needed for all stop place data
        return select + " AND (type IN ('TopographicPlace', 'FareZone') OR ("
                + String.join(" AND ", filters) + "))";
    }

    /**
     * Builds the select of a request for entity types whose {@code parent_refs} reference stop places.
     * Parking is the current example. The select returns these rows, all CURRENT or STALE:
     * <ul>
     *   <li>the entities of the requested types that match the filters and whose {@code parent_refs} holds a live StopPlace,</li>
     *   <li>the stop places that those entities reference, and every ancestor of those stop places,</li>
     *   <li>every TopographicPlace and every FareZone, because the filters never remove reference data.</li>
     * </ul>
     * The select returns no ScheduledStopPoint and no PassengerStopAssignment.
     * The query never returns an entity without a live parent stop place.
     * The filters apply to the row of the parent stop place that the query reads in the {@code EXISTS},
     * and not to the entity row. The query adds a stop place because a returned entity needs it,
     * so the query does not check the search key of an ancestor that it adds only for that reason.
     * The first bind parameter of the select is the array of the requested type names. The filter parameters follow it.
     */
    private static String childEntitiesSelect(List<String> filters) {
        // The filters name search_key without a prefix, so inside the EXISTS they read the parent stop place row s.
        String filterClause = filters.isEmpty() ? "" : " AND " + String.join(" AND ", filters);
        return """
            WITH RECURSIVE entities AS (
                SELECT k.id, k.parent_refs
                FROM ext_fintraffic_netex_entity k
                WHERE k.status IN ('STALE', 'CURRENT') AND k.type = ANY (?::text[])
                  AND EXISTS (
                      SELECT 1 FROM ext_fintraffic_netex_entity s
                      WHERE s.id = ANY (k.parent_refs) AND s.type = 'StopPlace' AND s.status IN ('STALE', 'CURRENT')
            """ + filterClause + """

                  )
            ), stop_places(id) AS (
                SELECT unnest(parent_refs) FROM entities
                UNION
                SELECT unnest(e.parent_refs)
                FROM ext_fintraffic_netex_entity e
                JOIN stop_places sp ON e.id = sp.id
                WHERE e.type = 'StopPlace' AND e.status IN ('STALE', 'CURRENT')
            )
            SELECT type, xml
            FROM ext_fintraffic_netex_entity
            WHERE status IN ('STALE', 'CURRENT') AND (
                type IN ('TopographicPlace', 'FareZone')
                OR id IN (SELECT id FROM entities)
                OR (type = 'StopPlace' AND id IN (SELECT id FROM stop_places))
            )
            """;
    }
}
