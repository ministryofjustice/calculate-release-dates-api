package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesBulkResponse
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.PrisonerReleaseDatesService

@RestController
@RequestMapping("/person", produces = [MediaType.APPLICATION_JSON_VALUE])
@Tag(name = "prisoner-release-dates-controller", description = "read only release dates for a prisoner")
class PrisonerReleaseDatesController(
  private val prisonerReleaseDatesService: PrisonerReleaseDatesService,
) {

  @GetMapping("/{prisonerNumber}/release-dates")
  @PreAuthorize("hasAnyRole('CALCULATE_RELEASE_DATES__RELEASE_DATES__RO')")
  @Operation(
    summary = "Get release dates for a prisoner",
    description = "Read only lookup of the individual release dates on the prisoners latest booking.",
  )
  @ApiResponses(
    value = [
      ApiResponse(responseCode = "200", description = "Release dates for the latest booking. A known prisoner with no recorded dates is returned with an empty dates list."),
      ApiResponse(responseCode = "401", description = "Unauthorised, requires a valid Oauth2 token"),
      ApiResponse(responseCode = "403", description = "Forbidden, requires role CALCULATE_RELEASE_DATES__RELEASE_DATES__RO"),
      ApiResponse(responseCode = "404", description = "Prisoner not known"),
    ],
  )
  fun getReleaseDates(
    @Parameter(required = true, example = "A1234BC", description = "The prisoner number")
    @PathVariable prisonerNumber: String,
  ): PrisonerReleaseDates = prisonerReleaseDatesService.getReleaseDates(prisonerNumber)

  @PostMapping("/release-dates", consumes = [MediaType.APPLICATION_JSON_VALUE])
  @PreAuthorize("hasAnyRole('CALCULATE_RELEASE_DATES__RELEASE_DATES__RO')")
  @Operation(
    summary = "Get release dates for multiple prisoners",
    description = "Lookup of the release dates for a list of prisoners ",
  )
  @ApiResponses(
    value = [
      ApiResponse(responseCode = "200", description = "Release dates for prisoners or notFound if prisoner does not exist"),
      ApiResponse(responseCode = "400", description = "Empty list or more than 1000 prisoner numbers"),
      ApiResponse(responseCode = "401", description = "Unauthorised, requires a valid Oauth2 token"),
      ApiResponse(responseCode = "403", description = "Forbidden, requires role CALCULATE_RELEASE_DATES__RELEASE_DATES__RO"),
    ],
  )
  fun getReleaseDatesForPrisoners(@RequestBody request: ReleaseDatesRequest): ReleaseDatesBulkResponse = prisonerReleaseDatesService.getReleaseDates(request.prisonerNumbers)
}
