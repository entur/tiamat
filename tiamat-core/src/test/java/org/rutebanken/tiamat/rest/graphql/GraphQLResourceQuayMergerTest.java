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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;

public class GraphQLResourceQuayMergerTest extends AbstractGraphQLResourceIntegrationTest {

    @Test
    public void mergeQuays() {

        StopPlace stopPlace = new StopPlace();
        stopPlace.setName(new EmbeddableMultilingualString("Name"));
        stopPlace.setCentroid(geometryFactory.createPoint(new Coordinate(11.1, 60.1)));
        stopPlace.getOriginalIds().add("TEST:StopPlace:1234");
        stopPlace.getOriginalIds().add("TEST:StopPlace:5678");

        Quay fromQuay = new Quay();
        fromQuay.setCompassBearing(90f);
        fromQuay.setCentroid(geometryFactory.createPoint(new Coordinate(11.2, 60.2)));
        fromQuay.getOriginalIds().add("TEST:Quay:123401");
        fromQuay.getOriginalIds().add("TEST:Quay:567801");


        Quay toQuay = new Quay();
        toQuay.setCompassBearing(90f);
        toQuay.setCentroid(geometryFactory.createPoint(new Coordinate(11.21, 60.21)));
        toQuay.getOriginalIds().add("TEST:Quay:432101");
        toQuay.getOriginalIds().add("TEST:Quay:876501");

        Quay quayToKeepUnaltered = new Quay();
        quayToKeepUnaltered.setCompassBearing(180f);
        quayToKeepUnaltered.setCentroid(geometryFactory.createPoint(new Coordinate(11.211, 60.211)));
        quayToKeepUnaltered.getOriginalIds().add("TEST:Quay:432102");

        stopPlace.getQuays().add(fromQuay);
        stopPlace.getQuays().add(toQuay);
        stopPlace.getQuays().add(quayToKeepUnaltered);

        stopPlace = saveStopPlaceTransactional(stopPlace);

        assertThat(stopPlace.getQuays()).hasSize(3);

        //Calling GraphQL-api to merge Quays
        String graphQlJsonQuery = """
                mutation {
                  stopPlace: mergeQuays (
                          stopPlaceId: "%s",
                          fromQuayId: "%s",
                          toQuayId: "%s",
                       ) {
                            id
                            importedId
                            name { value }
                            ...on StopPlace {
                                quays {
                                    id
                                    geometry { type coordinates }
                                    compassBearing
                                    importedId
                                }
                            }
                        }
                 }""".formatted(stopPlace.getNetexId(),fromQuay.getNetexId(),toQuay.getNetexId());


        Set<String> originalIds = new HashSet<>();
        originalIds.addAll(toQuay.getOriginalIds());
        originalIds.addAll(fromQuay.getOriginalIds());

        executeGraphqQLQueryOnly(graphQlJsonQuery)
                .body("data.stopPlace.id", comparesEqualTo(stopPlace.getNetexId()))
                .body("data.stopPlace.quays", hasSize(2))
                .rootPath("data.stopPlace.quays.find { it.id == '" +toQuay.getNetexId() + "'}")
                .body("importedId", containsInAnyOrder(originalIds.toArray()))
                .rootPath("data.stopPlace.quays.find { it.id == '" + quayToKeepUnaltered.getNetexId() + "'}")
                .body("importedId", containsInAnyOrder(quayToKeepUnaltered.getOriginalIds().toArray()));

    }

    @Test
    public void mergedQuayWithTranslationsInSameLanguageCanBeSavedAgain() {
        StopPlace stopPlace = new StopPlace();
        stopPlace.setName(new EmbeddableMultilingualString("Name"));
        stopPlace.setCentroid(geometryFactory.createPoint(new Coordinate(11.1, 60.1)));

        Quay fromQuay = quayWithSwedishTranslation("Vintergatan V", 11.2);
        Quay toQuay = quayWithSwedishTranslation("Vintergatan Ö", 11.21);
        stopPlace.getQuays().add(fromQuay);
        stopPlace.getQuays().add(toQuay);

        stopPlace = saveStopPlaceTransactional(stopPlace);

        String mergeMutation = """
                mutation {
                  stopPlace: mergeQuays (
                          stopPlaceId: "%s",
                          fromQuayId: "%s",
                          toQuayId: "%s",
                       ) {
                            id
                            ...on StopPlace {
                                quays {
                                    id
                                    alternativeNames { nameType name { value lang } }
                                }
                            }
                        }
                 }""".formatted(stopPlace.getNetexId(), fromQuay.getNetexId(), toQuay.getNetexId());

        List<Map<String, Object>> mergedNames = executeGraphqQLQueryOnly(mergeMutation)
                .body("errors", nullValue())
                .extract().path("data.stopPlace.quays.find { it.id == '" + toQuay.getNetexId() + "' }.alternativeNames");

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
                        quays: [{id: "%s", alternativeNames: [%s]}]
                    }) {
                      id
                      quays {
                        id
                        alternativeNames { nameType name { value lang } }
                      }
                    }
                }
                """.formatted(stopPlace.getNetexId(), toQuay.getNetexId(), alternativeNamesInput);

        executeGraphqQLQueryOnly(saveMutation)
                .body("errors", nullValue())
                .rootPath("data.stopPlace[0].quays.find { it.id == '" + toQuay.getNetexId() + "'}")
                .body("alternativeNames", hasSize(1))
                .body("alternativeNames[0].name.value", comparesEqualTo("Vintergatan Ö"));
    }

    private Quay quayWithSwedishTranslation(String translation, double longitude) {
        Quay quay = new Quay();
        quay.setCompassBearing(90f);
        quay.setCentroid(geometryFactory.createPoint(new Coordinate(longitude, 60.2)));
        AlternativeName alternativeName = new AlternativeName();
        alternativeName.setNameType(NameTypeEnumeration.TRANSLATION);
        alternativeName.setName(new EmbeddableMultilingualString(translation, "sv"));
        quay.getAlternativeNames().add(alternativeName);
        return quay;
    }

}
