package org.rutebanken.tiamat.ext.fintraffic.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.Explode;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.enums.ParameterStyle;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.rutebanken.tiamat.ext.fintraffic.FintrafficConstants;
import org.rutebanken.tiamat.ext.fintraffic.api.model.FintrafficReadApiSearchKey;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityType;
import org.rutebanken.tiamat.model.VehicleModeEnumeration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Set;

@Profile("fintraffic-read-api")
@Controller
@Tag(name = "Read API")
public class FintrafficApiController {
    private final ReadApiNetexPublicationDeliveryService readApiNetexPublicationDeliveryService;

    public FintrafficApiController(
            ReadApiNetexPublicationDeliveryService readApiNetexPublicationDeliveryService
    ) {
        this.readApiNetexPublicationDeliveryService = readApiNetexPublicationDeliveryService;
    }

    @Operation(
            summary = "Get stop places, parkings and related entities as NeTEx Nordic",
            description = "Without a parameter, the API returns every cached entity. "
                    + "Each parameter takes several values as a repeated parameter. "
                    + "The filters apply to stop places, and to the parkings, scheduled stop points and "
                    + "passenger stop assignments of those stop places. "
                    + "A stop place matches a parameter when it has any one of the values of that parameter. "
                    + "A child stop place matches on its own values and on the values of its parent stop place. "
                    + "A stop place is in the response only when it matches every parameter that the request sets. "
                    + "A parking without a parent stop place never matches a filter. "
                    + "The filters do not remove municipality topographic places or valid fare zones. "
                    + "To get parking data, set the parameter entityTypes to Parking. "
                    + "The response then holds the parkings, the stop places that the parkings reference, "
                    + "and the parents of those stop places. "
                    + "It holds no scheduled stop points and no passenger stop assignments. "
                    + "It holds the municipality topographic places and the fare zones, as for the other filters. "
                    + "A parking is in the response only when its parent stop place exists and is not deleted. "
                    + "The other parameters select the parkings through the parent stop place, and every parameter must match. "
                    + "Examples. "
                    + "Every parking and its stop place: ?entityTypes=Parking. "
                    + "The parkings of the stop places in one municipality: ?entityTypes=Parking&municipalityCodes=091. "
                    + "The parkings of the stop places of one area: ?entityTypes=Parking&areaCodes=HSL. "
                    + "Full stop data that includes the parkings: no entityTypes parameter."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "A NeTEx Nordic PublicationDelivery document.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_XML_VALUE,
                            schema = @Schema(
                                    name = "PublicationDelivery",
                                    type = "object",
                                    description = "The NeTEx Nordic PublicationDelivery root element. "
                                            + "Examples of the NeTEx Nordic profile: https://github.com/entur/profile-examples/tree/master/netex"
                            ),
                            examples = @ExampleObject(
                                    name = "PublicationDelivery",
                                    value = ReadApiOpenApiExamples.PUBLICATION_DELIVERY
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "A parameter value is not valid.",
                    content = @Content
            )
    })
    @GetMapping("/fintraffic/v1/stops")
    public void getNetexStream(
            @Parameter(
                    name = "transportModes",
                    in = ParameterIn.QUERY,
                    description = "Return only stop places that have one of these transport modes, "
                            + "with their parkings, scheduled stop points and passenger stop assignments. "
                            + "A parent stop place also has the modes of its children.",
                    style = ParameterStyle.FORM,
                    explode = Explode.TRUE,
                    array = @ArraySchema(schema = @Schema(
                            type = "string",
                            allowableValues = {"air", "bus", "coach", "ferry", "metro", "rail", "trolleyBus",
                                    "tram", "water", "cableway", "funicular", "lift", "other"}
                    ))
            )
            @RequestParam(value = "transportModes", required = false) String[] transportMode,
            @Parameter(
                    name = "areaCodes",
                    in = ParameterIn.QUERY,
                    description = "Return only stop places in the area of one of these competent transport authorities, "
                            + "with their parkings, scheduled stop points and passenger stop assignments. "
                            + "A code has three upper-case letters, for example HSL.",
                    style = ParameterStyle.FORM,
                    explode = Explode.TRUE,
                    array = @ArraySchema(schema = @Schema(
                            type = "string",
                            pattern = "^" + FintrafficConstants.AREA_CODE_REGEX + "$",
                            example = "HSL"
                    ))
            )
            @RequestParam(value = "areaCodes", required = false) String[] areaCode,
            @Parameter(
                    name = "municipalityCodes",
                    in = ParameterIn.QUERY,
                    description = "Return only stop places in these municipalities, "
                            + "with their parkings, scheduled stop points and passenger stop assignments. "
                            + "A code is the municipality code of Statistics Finland, for example 091 for Helsinki.",
                    style = ParameterStyle.FORM,
                    explode = Explode.TRUE,
                    array = @ArraySchema(schema = @Schema(
                            type = "string",
                            pattern = "^" + FintrafficConstants.MUNICIPALITY_CODE_REGEX + "$",
                            example = "091"
                    ))
            )
            @RequestParam(value = "municipalityCodes", required = false) String[] municipalityCode,
            @Parameter(
                    name = "entityTypes",
                    in = ParameterIn.QUERY,
                    description = "Return only these entity types. The only value is Parking. "
                            + "The value is case-sensitive. "
                            + "With Parking, the response holds the parkings, the stop places that they reference, "
                            + "the parents of those stop places, the municipality topographic places and the fare zones. "
                            + "It holds no scheduled stop points and no passenger stop assignments. "
                            + "Without this parameter, the response holds every entity type.",
                    style = ParameterStyle.FORM,
                    explode = Explode.TRUE,
                    array = @ArraySchema(schema = @Schema(
                            type = "string",
                            allowableValues = {"Parking"}
                    ))
            )
            @RequestParam(value = "entityTypes", required = false) String[] entityType,
            @Parameter(hidden = true) HttpServletResponse response
    ) {
        Set<ReadApiEntityType> entityTypes;
        try {
            validateTransportModes(transportMode);
            FintrafficConstants.validateAreaCodes(areaCode);
            FintrafficConstants.validateMunicipalityCodes(municipalityCode);
            entityTypes = parseEntityTypes(entityType);
        } catch (IllegalArgumentException e) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return;
        }

        response.setContentType(MediaType.APPLICATION_XML_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setBufferSize(32 * 1024); // 32 KB buffer size for efficient streaming

        try (OutputStream outputStream = response.getOutputStream()) {
            FintrafficReadApiSearchKey searchKey = new FintrafficReadApiSearchKey(transportMode, areaCode, municipalityCode);
            readApiNetexPublicationDeliveryService.streamPublicationDelivery(searchKey, entityTypes, outputStream);
        } catch (IOException e) {
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    private static Set<ReadApiEntityType> parseEntityTypes(String[] entityTypes) {
        if (entityTypes == null) {
            return Set.of();
        }
        Set<ReadApiEntityType> parsed = EnumSet.noneOf(ReadApiEntityType.class);
        for (String value : entityTypes) {
            parsed.add(ReadApiEntityType.fromValue(value));
        }
        return Set.copyOf(parsed);
    }

    private void validateTransportModes(String[] transportModes) {
        if (transportModes != null) {
            for (String mode : transportModes) {
                VehicleModeEnumeration.fromValue(mode);
            }
        }
    }
}
