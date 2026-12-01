package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import java.time.LocalDateTime

data class SentenceCalculationSummary(
  val bookingId: Long,
  val offenderNo: String,
  val offenderSentCalculationId: Long,
  val calculationDate: LocalDateTime,
  val commentText: String? = null,
  val calculationReason: String,
  val calculatedByUserId: String,
)
