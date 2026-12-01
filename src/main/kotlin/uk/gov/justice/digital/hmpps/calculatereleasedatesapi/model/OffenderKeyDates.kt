package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationRequest
import java.time.LocalDate
import java.time.LocalDateTime

data class OffenderKeyDates(
  val reasonCode: String,
  val calculatedAt: LocalDateTime,
  val comment: String? = null,
  val homeDetentionCurfewEligibilityDate: LocalDate? = null,
  val earlyTermDate: LocalDate? = null,
  val midTermDate: LocalDate? = null,
  val lateTermDate: LocalDate? = null,
  val dtoPostRecallReleaseDate: LocalDate? = null,
  val automaticReleaseDate: LocalDate? = null,
  val conditionalReleaseDate: LocalDate? = null,
  val paroleEligibilityDate: LocalDate? = null,
  val nonParoleDate: LocalDate? = null,
  val licenceExpiryDate: LocalDate? = null,
  val postRecallReleaseDate: LocalDate? = null,
  val sentenceExpiryDate: LocalDate? = null,
  val topupSupervisionExpiryDate: LocalDate? = null,
  val earlyRemovalSchemeEligibilityDate: LocalDate? = null,
  val effectiveSentenceEndDate: LocalDate? = null,
  val sentenceLength: String? = null,
  val homeDetentionCurfewApprovedDate: LocalDate? = null,
  val tariffDate: LocalDate? = null,
  val tariffExpiredRemovalSchemeEligibilityDate: LocalDate? = null,
  val approvedParoleDate: LocalDate? = null,
  val releaseOnTemporaryLicenceDate: LocalDate? = null,
  val judiciallyImposedSentenceLength: String? = null,
  val homeDetentionCurfewEligibilityDateOverridden: Boolean = false,
  val conditionalReleaseDateOverridden: Boolean = false,
  val licenceExpiryDateOverridden: Boolean = false,
  val sentenceExpiryDateOverridden: Boolean = false,
  val nonParoleDateOverridden: Boolean = false,
  val automaticReleaseDateOverridden: Boolean = false,
  val topupSupervisionExpiryDateOverridden: Boolean = false,
  val paroleEligibilityDateOverridden: Boolean = false,
  val calculatedByUserId: String,
) {
  companion object {
    fun minimalRequiredToMatchOnTheCalculationReference(calculationRequest: CalculationRequest): OffenderKeyDates = OffenderKeyDates(
      reasonCode = calculationRequest.reasonForCalculation?.nomisReason ?: "NEW",
      calculatedAt = calculationRequest.calculatedAt,
      comment = "Generated from a calculation request with reference: ${calculationRequest.calculationReference}", // this allows it to be linked in the latest calculation service
      calculatedByUserId = calculationRequest.calculatedByUsername,
    )
  }
}
