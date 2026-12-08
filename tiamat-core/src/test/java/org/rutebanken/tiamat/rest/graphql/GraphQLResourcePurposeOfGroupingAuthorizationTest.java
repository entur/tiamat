package org.rutebanken.tiamat.rest.graphql;

import org.junit.After;
import org.junit.Test;
import org.rutebanken.tiamat.auth.MockedRoleAssignmentExtractor;
import org.rutebanken.tiamat.auth.RoleAssignmentListBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

public class GraphQLResourcePurposeOfGroupingAuthorizationTest extends AbstractGraphQLResourceIntegrationTest {

    private static final String CREATE_PURPOSE_OF_GROUPING = """
            mutation {
              purposeOfGrouping: mutatePurposeOfGrouping(PurposeOfGrouping: {
                name: { value: "railStationAssociatedStops" }
              }) {
                id
                name { value }
              }
            }
            """;

    @Autowired
    private MockedRoleAssignmentExtractor mockedRoleAssignmentExtractor;

    @After
    public void resetRoleAssignments() {
        mockedRoleAssignmentExtractor.reset();
    }

    @Test
    public void createWithoutRolesIsDenied() {
        mockedRoleAssignmentExtractor.setNextReturnedRoleAssignment(Collections.emptyList());
        mockedRoleAssignmentExtractor.setPersistent(true);

        executeGraphqQLQueryOnly(CREATE_PURPOSE_OF_GROUPING, HttpStatus.FORBIDDEN.value());

        assertThat(purposeOfGroupingRepository.findAll()).isEmpty();
    }

    @Test
    public void createWithRoleScopedToStopPlacesIsDenied() {
        mockedRoleAssignmentExtractor.setNextReturnedRoleAssignment(
                RoleAssignmentListBuilder.builder().withStopPlaceOfType("*").build());
        mockedRoleAssignmentExtractor.setPersistent(true);

        executeGraphqQLQueryOnly(CREATE_PURPOSE_OF_GROUPING, HttpStatus.FORBIDDEN.value());

        assertThat(purposeOfGroupingRepository.findAll()).isEmpty();
    }

    @Test
    public void createWithAccessToAllEntityTypesIsAllowed() {
        mockedRoleAssignmentExtractor.setNextReturnedRoleAssignment(
                RoleAssignmentListBuilder.builder().withAccessAllAreas().build());
        mockedRoleAssignmentExtractor.setPersistent(true);

        executeGraphqQLQueryOnly(CREATE_PURPOSE_OF_GROUPING)
                .body("errors", nullValue())
                .body("data.purposeOfGrouping.id", notNullValue())
                .body("data.purposeOfGrouping.name.value", equalTo("railStationAssociatedStops"));

        assertThat(purposeOfGroupingRepository.findAll()).hasSize(1);
    }
}
