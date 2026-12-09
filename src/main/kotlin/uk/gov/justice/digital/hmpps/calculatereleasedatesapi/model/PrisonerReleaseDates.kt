package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import io.swagger.v3.oas.annotations.media.Schema
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import java.time.LocalDate

enum class ReleaseDatesSourceType {
  BOOKING,
}

data class ReleaseDatesSource(
  val type: ReleaseDatesSourceType,
  val bookingId: Long,
)

data class ReleaseDateValue(
  val type: ReleaseDateType,
  val date: LocalDate,
)

@Schema(description = "SLEDs are not currently returned (SED and LED are returned though).")
data class PrisonerReleaseDates(
  val prisonerNumber: String,
  val source: ReleaseDatesSource,
  val dates: List<ReleaseDateValue>,
)
