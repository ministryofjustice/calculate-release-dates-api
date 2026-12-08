package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import java.time.LocalDate

data class DateAndAwarded(
  val date: LocalDate,
  val awarded: Long,
)
