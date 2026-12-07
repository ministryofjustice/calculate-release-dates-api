package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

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

data class PrisonerReleaseDates(
  val prisonerNumber: String,
  val source: ReleaseDatesSource,
  val dates: List<ReleaseDateValue>,
)
