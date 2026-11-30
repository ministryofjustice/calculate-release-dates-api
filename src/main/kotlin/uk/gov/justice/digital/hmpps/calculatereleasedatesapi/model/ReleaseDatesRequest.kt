package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotEmpty

data class ReleaseDatesRequest(
  @Schema(description = "Prisoner numbers to retrieve. Duplicates are accepted and collapsed.", example = "[A1234BC, B2345CD, Z9999ZZ]")
  @NotEmpty
  @Min(1)
  @Max(1000)
  val prisonerNumbers: List<String>,
)
