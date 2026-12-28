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

package org.rutebanken.tiamat.rest.graphql;

import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.rutebanken.tiamat.model.AlternativeName;
import org.rutebanken.tiamat.model.EmbeddableMultilingualString;
import org.rutebanken.tiamat.model.NameTypeEnumeration;
import org.rutebanken.tiamat.model.Quay;
import org.rutebanken.tiamat.model.StopPlace;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;

public class GraphQLResourceStopPlaceMergerTest extends AbstractGraphQLResourceIntegrationTest {

    @Test
    public void mergeStopPlaces() {

        StopPlace fromStopPlace = new StopPlace();
        fromStopPlace.setName(new EmbeddableMultilingualString("Name"));
        fromStopPlace.setCentroid(geometryFactory.createPoint(new Coordinate(11.1, 60.1)));
        fromStopPlace.getOriginalIds().add("TEST:StopPlace:1234");
        fromStopPlace.getOriginalIds().add("TEST:StopPlace:5678");



        Quay fromQuay = new Quay();
        fromQuay.setCompassBearing(90f);
        fromQuay.setCentroid(geometryFactory.createPoint(new Coordinate(11.2, 60.2)));
        fromQuay.getOriginalIds().add("TEST:Quay:123401");
        fromQuay.getOriginalIds().add("TEST:Quay:567801");

        fromStopPlace.getQuays().add(fromQuay);


        StopPlace toStopPlace = new StopPlace();
        toStopPlace.setName(new EmbeddableMultilingualString("Name 2"));
        toStopPlace.setCentroid(geometryFactory.createPoint(new Coordinate(11.11, 60.11)));
        toStopPlace.getOriginalIds().add("TEST:StopPlace:4321");
        toStopPlace.getOriginalIds().add("TEST:StopPlace:8765");


        Quay toQuay = new Quay();
        toQuay.setCompassBearing(90f);
        toQuay.setCentroid(geometryFactory.createPoint(new Coordinate(11.21, 60.21)));
        toQuay.getOriginalIds().add("TEST:Quay:432101");
        toQuay.getOriginalIds().add("TEST:Quay:876501");

        toStopPlace.getQuays().add(toQuay);


        fromStopPlace = saveStopPlaceTransactional(fromStopPlace);
        toStopPlace = saveStopPlaceTransactional(toStopPlace);

        //Calling GraphQL-api to merge StopPlaces
        String graphQlJsonQuery = """
                mutation {
                  stopPlace: mergeStopPlaces (
                          fromStopPlaceId: "%s",
                          toStopPlaceId:"%s"
                       ) {
                      id
                      importedId

                      ...on StopPlace {
                          name { value }
                          quays {
                            id
                            geometry { type coordinates }
                            compassBearing
                          }
                      }
                    }
                }
                """.formatted(fromStopPlace.getNetexId(),toStopPlace.getNetexId());

        Set<String> originalIds = new HashSet<>();
        originalIds.addAll(fromStopPlace.getOriginalIds());
        originalIds.addAll(toStopPlace.getOriginalIds());

        executeGraphqQLQueryOnly(graphQlJsonQuery)
                .body("data.stopPlace.id", comparesEqualTo(toStopPlace.getNetexId()))
                .body("data.stopPlace.importedId", containsInAnyOrder(originalIds.toArray()))
                .body("data.stopPlace.quays", hasSize(fromStopPlace.getQuays().size() + toStopPlace.getQuays().size()));

    }

    @Test
    public void mergedStopPlaceWithTranslationsInSameLanguageCanBeSavedAgain() {
        StopPlace fromStopPlace = stopPlaceWithSwedishTranslation("From", "Vintergatan V", 11.1);
        StopPlace toStopPlace = stopPlaceWithSwedishTranslation("To", "Vintergatan Ö", 11.11);

        fromStopPlace = saveStopPlaceTransactional(fromStopPlace);
        toStopPlace = saveStopPlaceTransactional(toStopPlace);

        String mergeMutation = """
                mutation {
                  stopPlace: mergeStopPlaces (
                          fromStopPlaceId: "%s",
                          toStopPlaceId:"%s"
                       ) {
                      id
                      ...on StopPlace {
                          alternativeNames { nameType name { value lang } }
                      }
                    }
                }
                """.formatted(fromStopPlace.getNetexId(), toStopPlace.getNetexId());

        List<Map<String, Object>> mergedNames = executeGraphqQLQueryOnly(mergeMutation)
                .body("errors", nullValue())
                .extract().path("data.stopPlace.alternativeNames");

        String alternativeNamesInput = mergedNames.stream()
                .map(alternativeName -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> name = (Map<String, Object>) alternativeName.get("name");
                    return "{nameType: %s, name: {value: \"%s\", lang: \"%s\"}}"
                            .formatted(alternativeName.get("nameType"), name.get("value"), name.get("lang"));
                })
                .collect(Collectors.joining(", "));

        // Abzu sends the full alternative name list on every save.
        String saveMutation = """
                mutation {
                  stopPlace: mutateStopPlace (StopPlace: {
                        id: "%s"
                        alternativeNames: [%s]
                    }) {
                      id
                      alternativeNames { nameType name { value lang } }
                    }
                }
                """.formatted(toStopPlace.getNetexId(), alternativeNamesInput);

        executeGraphqQLQueryOnly(saveMutation)
                .body("errors", nullValue())
                .body("data.stopPlace[0].id", comparesEqualTo(toStopPlace.getNetexId()))
                .body("data.stopPlace[0].alternativeNames", hasSize(1))
                .body("data.stopPlace[0].alternativeNames[0].name.value", comparesEqualTo("Vintergatan Ö"));
    }

    private StopPlace stopPlaceWithSwedishTranslation(String name, String translation, double longitude) {
        StopPlace stopPlace = new StopPlace();
        stopPlace.setName(new EmbeddableMultilingualString(name));
        stopPlace.setCentroid(geometryFactory.createPoint(new Coordinate(longitude, 60.1)));
        AlternativeName alternativeName = new AlternativeName();
        alternativeName.setNameType(NameTypeEnumeration.TRANSLATION);
        alternativeName.setName(new EmbeddableMultilingualString(translation, "sv"));
        stopPlace.getAlternativeNames().add(alternativeName);
        return stopPlace;
    }
}
