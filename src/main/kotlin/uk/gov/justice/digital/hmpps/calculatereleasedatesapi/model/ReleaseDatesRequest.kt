package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import io.swagger.v3.oas.annotations.media.Schema

data class ReleaseDatesRequest(
  @Schema(description = "Prisoner numbers to retrieve. Duplicates are accepted and collapsed.", example = "[A1234BC, B2345CD, Z9999ZZ]")
  val prisonerNumbers: List<String>,
)
