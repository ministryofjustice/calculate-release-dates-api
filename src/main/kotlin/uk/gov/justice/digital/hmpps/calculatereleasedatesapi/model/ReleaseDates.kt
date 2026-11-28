package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "Release dates for the prisoner's latest booking or period of custody")
data class ReleaseDates(
  @Schema(description = "The unique NOMIS prisoner number")
  val prisonerNumber: String,
  @Schema(description = "The source from which the Release Dates have been calculated")
  val source: ReleaseDatesSource,
  @Schema(description = "The list of recorded release dates for the given source")
  val dates: List<ReleaseDate>,
)
