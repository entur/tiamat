/*
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by
 * the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 *   https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 */

package org.rutebanken.tiamat.rest.graphql.fetchers;

import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.DelegatingDataFetchingEnvironment;
import org.rutebanken.tiamat.dtoassembling.dto.StopPlaceClusterDto;
import org.rutebanken.tiamat.model.StopPlace;
import org.rutebanken.tiamat.repository.StopPlaceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.IGNORE_STOPPLACE_ID;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.INCLUDE_EXPIRED;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.LATITUDE_MAX;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.LATITUDE_MIN;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.LONGITUDE_MAX;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.LONGITUDE_MIN;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.POINT_IN_TIME;
import static org.rutebanken.tiamat.rest.graphql.GraphQLNames.ZOOM;

@Service("stopPlaceMapFetcher")
@Transactional(readOnly = true)
public class StopPlaceMapFetcher implements DataFetcher<StopPlaceMapFetcher.StopPlaceMap> {

    public record StopPlaceMap(boolean clustered, boolean truncated, List<Cluster> clusters, List<StopPlace> stopPlaces) {
    }

    public record Cluster(long count, double longitude, double latitude,
                          double lonMin, double latMin, double lonMax, double latMax,
                          StopPlace stopPlace) {

        static Cluster of(StopPlaceClusterDto dto, StopPlace stopPlace) {
            return new Cluster(dto.count(), dto.longitude(), dto.latitude(),
                    dto.lonMin(), dto.latMin(), dto.lonMax(), dto.latMax(), stopPlace);
        }
    }

    private static final double EARTH_CIRCUMFERENCE_METERS = 40_075_016.686;
    private static final int TILE_SIZE_PIXELS = 256;

    private final StopPlaceRepository stopPlaceRepository;
    private final StopPlaceFetcher stopPlaceFetcher;
    private final int individualStopPlacesFromZoom;
    private final int clusterCellSizePixels;
    private final int maxClusters;

    StopPlaceMapFetcher(StopPlaceRepository stopPlaceRepository,
                        StopPlaceFetcher stopPlaceFetcher,
                        @Value("${tiamat.graphql.map.individual-stop-places-from-zoom:14}") int individualStopPlacesFromZoom,
                        @Value("${tiamat.graphql.map.cluster-cell-size-pixels:60}") int clusterCellSizePixels,
                        @Value("${tiamat.graphql.map.max-clusters:5000}") int maxClusters) {
        this.stopPlaceRepository = stopPlaceRepository;
        this.stopPlaceFetcher = stopPlaceFetcher;
        this.individualStopPlacesFromZoom = individualStopPlacesFromZoom;
        this.clusterCellSizePixels = clusterCellSizePixels;
        this.maxClusters = maxClusters;
    }

    @Override
    @SuppressWarnings("unchecked")
    public StopPlaceMap get(DataFetchingEnvironment environment) {
        int zoom = environment.getArgument(ZOOM);

        if (zoom >= individualStopPlacesFromZoom) {
            Page<StopPlace> stopPlaces = (Page<StopPlace>) stopPlaceFetcher.get(withPointInTimeDefaultedToNow(environment));
            return new StopPlaceMap(false, false, List.of(), stopPlaces.getContent());
        }

        // One extra row tells whether the limit cut clusters off.
        List<StopPlaceClusterDto> clusters = stopPlaceRepository.findStopPlaceClustersWithin(
                doubleArgument(environment, LONGITUDE_MIN),
                doubleArgument(environment, LATITUDE_MIN),
                doubleArgument(environment, LONGITUDE_MAX),
                doubleArgument(environment, LATITUDE_MAX),
                cellSizeMeters(zoom),
                pointInTime(environment),
                environment.getArgument(IGNORE_STOPPLACE_ID),
                maxClusters + 1);
        boolean truncated = clusters.size() > maxClusters;
        List<StopPlaceClusterDto> kept = truncated ? clusters.subList(0, maxClusters) : clusters;
        return new StopPlaceMap(true, truncated, withSingleStopPlaces(kept), List.of());
    }

    /**
     * A single-stop cluster whose stop place was deleted after the cluster query is dropped.
     */
    private List<Cluster> withSingleStopPlaces(List<StopPlaceClusterDto> clusters) {
        List<Long> singleStopPlaceIds = clusters.stream()
                .map(StopPlaceClusterDto::singleStopPlaceId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, StopPlace> stopPlacesById = stopPlaceRepository.findAllById(singleStopPlaceIds).stream()
                .collect(Collectors.toMap(StopPlace::getId, Function.identity()));
        return clusters.stream()
                .filter(cluster -> cluster.singleStopPlaceId() == null || stopPlacesById.containsKey(cluster.singleStopPlaceId()))
                .map(cluster -> Cluster.of(cluster, stopPlacesById.get(cluster.singleStopPlaceId())))
                .toList();
    }

    public double cellSizeMeters(int zoom) {
        return EARTH_CIRCUMFERENCE_METERS / (TILE_SIZE_PIXELS * Math.pow(2, zoom)) * clusterCellSizePixels;
    }

    /**
     * Without a point in time, stopPlaceBBox also returns expired stop places. Clusters default to now, so individual
     * mode does too. StopPlaceFetcher still drops the point in time for includeExpired.
     */
    private static DataFetchingEnvironment withPointInTimeDefaultedToNow(DataFetchingEnvironment environment) {
        if (environment.getArgument(POINT_IN_TIME) != null) {
            return environment;
        }
        Map<String, Object> arguments = new HashMap<>(environment.getArguments());
        arguments.put(POINT_IN_TIME, Instant.now());
        return new DelegatingDataFetchingEnvironment(environment) {
            @Override
            public Map<String, Object> getArguments() {
                return arguments;
            }

            @Override
            public boolean containsArgument(String name) {
                return arguments.containsKey(name) || environment.containsArgument(name);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> T getArgument(String name) {
                return arguments.containsKey(name) ? (T) arguments.get(name) : environment.getArgument(name);
            }

            @Override
            public <T> T getArgumentOrDefault(String name, T defaultValue) {
                T value = getArgument(name);
                return value != null ? value : defaultValue;
            }
        };
    }

    private static Instant pointInTime(DataFetchingEnvironment environment) {
        if (Boolean.TRUE.equals(environment.getArgument(INCLUDE_EXPIRED))) {
            return null;
        }
        Instant pointInTime = environment.getArgument(POINT_IN_TIME);
        return pointInTime != null ? pointInTime : Instant.now();
    }

    private static double doubleArgument(DataFetchingEnvironment environment, String name) {
        return ((BigDecimal) environment.getArgument(name)).doubleValue();
    }
}
