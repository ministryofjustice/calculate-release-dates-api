package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.ApplicableLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.FTRLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.SDSLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.SnapshotName
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.util.isBeforeOrEqualTo
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class SentenceCalculation(
  val unadjustedReleaseDate: UnadjustedReleaseDate,
  var adjustments: SentenceAdjustments,
  val calculateErsed: Boolean,
  val sentence: CalculableSentence = unadjustedReleaseDate.sentence,
  var lastDayOfUal: LocalDate? = null,
) {

  var applicableFtrLegislation: ApplicableLegislation<FTRLegislation>? = null
  var applicableSdsLegislation: ApplicableLegislation<SDSLegislation>? = null
  val releaseDateSnapshots: MutableMap<SnapshotName, DateAndAwarded> = mutableMapOf()

  val releaseDateCalculation: ReleaseDateCalculation get() = unadjustedReleaseDate.releaseDateCalculation
  val numberOfDaysToSentenceExpiryDate: Int get() = releaseDateCalculation.numberOfDaysToSentenceExpiryDate
  val numberOfDaysToDeterminateReleaseDateDecimal: BigDecimal get() = releaseDateCalculation.numberOfDaysToDeterminateReleaseDateDecimal
  val numberOfDaysToDeterminateReleaseDate: Int get() = releaseDateCalculation.numberOfDaysToDeterminateReleaseDate
  val unadjustedExpiryDate get() = unadjustedReleaseDate.unadjustedExpiryDate
  val unadjustedDeterminateReleaseDate get() = unadjustedReleaseDate.unadjustedDeterminateReleaseDate
  val unadjustedPostRecallReleaseDate: LocalDate? get() = unadjustedReleaseDate.unadjustedPostRecallReleaseDate

  val adjustedDeterminateReleaseDate: LocalDate
    get() {
      val date = adjustedUncappedDeterminateReleaseDate.minusDays(adjustments.unusedAdaDays)
      return if (date.isAfter(sentence.sentencedAt)) {
        date
      } else {
        sentence.sentencedAt
      }
    }

  val adjustedDeterminateReleaseDateAndAwarded: DateAndAwarded
    get() {
      return DateAndAwarded(adjustedDeterminateReleaseDate, adjustments.awardedDuringCustody - adjustments.servedAdaDays - adjustments.unusedAdaDays)
    }

  fun getDateByType(type: ReleaseDateType): LocalDate? = when (type) {
    ReleaseDateType.ARD -> adjustedDeterminateReleaseDate
    ReleaseDateType.CRD -> adjustedDeterminateReleaseDate
    ReleaseDateType.PRRD -> adjustedPostRecallReleaseDate
    ReleaseDateType.LED -> licenceExpiryDate
    ReleaseDateType.SED -> expiryDate
    ReleaseDateType.NPD -> nonParoleDate
    ReleaseDateType.PED -> extendedDeterminateParoleEligibilityDate
    ReleaseDateType.SLED -> expiryDate
    ReleaseDateType.HDCED -> homeDetentionCurfewEligibilityDate
    ReleaseDateType.NCRD -> notionalConditionalReleaseDate
    else -> null
  }

  fun isImmediateRelease(): Boolean = sentence.sentencedAt == adjustedDeterminateReleaseDate

  fun isImmediateCustodyRelease(): Boolean = isImmediateRelease() && (1 - adjustments.adjustmentsForInitialRelease()) == releaseDateCalculation.numberOfDaysToDeterminateReleaseDate.toLong()

  val numberOfDaysToAddToLicenceExpiryDate: Int
    get() {
      if (!sentence.isRecall() && adjustments.deductions >= releaseDateCalculation.numberOfDaysToDeterminateReleaseDate) {
        return (adjustments.deductions - releaseDateCalculation.numberOfDaysToDeterminateReleaseDate).toInt()
      }
      return 0
    }

  val adjustedExpiryDate: LocalDate
    get() {
      val isNotExtended = extendedDeterminateParoleEligibilityDate == null
      val maxDeterminateDeductions = numberOfDaysToDeterminateReleaseDate.toLong() + adjustments.additionsAppliedToDeterminateRelease()
      val amountOfAdjustmentsToApply = if (isNotExtended && !sentence.isRecall() && isImmediateRelease() && adjustments.deductions > maxDeterminateDeductions) {
        -maxDeterminateDeductions
      } else {
        adjustments.adjustmentsForLicenceExpiry()
      }
      return unadjustedReleaseDate.unadjustedExpiryDate
        .plusDays(amountOfAdjustmentsToApply)
    }

  val releaseDateWithoutAwarded: LocalDate
    get() {
      return this.unadjustedReleaseDate.unadjustedDeterminateReleaseDate
        .plusDays(adjustments.adjustmentsForInitialReleaseWithoutAwarded())
    }

  val adjustedUncappedDeterminateReleaseDate: LocalDate
    get() {
      return releaseDateWithoutAwarded.plusDays(
        adjustments.awardedDuringCustody - adjustments.servedAdaDays,
      )
    }

  val adjustedPostRecallReleaseDate: LocalDate?
    get() {

      if (!sentence.isRecall()) {
        return null
      }

      if (unadjustedReleaseDate.isStandardRecallCalculation == true) {
        return expiryDate
      }

      if (sentence.recallType?.isFixedTermRecall == false) {
        return null
      }

      val postRecallReleaseDateWithUal = unadjustedPostRecallReleaseDate?.plusDays(adjustments.ualAfterFtr)

      val earliestApplicableDate = applicableFtrLegislation?.earliestApplicableDate
      val overrideWithTrancheDate = earliestApplicableDate != null &&
        postRecallReleaseDateWithUal != null &&
        postRecallReleaseDateWithUal.isBeforeOrEqualTo(earliestApplicableDate)

      val ualAdjustedDate = if (overrideWithTrancheDate) earliestApplicableDate else postRecallReleaseDateWithUal

      // Fixed term recalls only apply adjustments from return to custody date
      val fixedTermRecallRelease = ualAdjustedDate?.plusDays(
        adjustments.awardedAfterDeterminateRelease,
      )

      return minOf(fixedTermRecallRelease!!, expiryDate)
    }

  // Non Parole Date (NPD)
  var numberOfDaysToNonParoleDate: Long = 0
  var nonParoleDate: LocalDate? = null

  val unadjustedExtendedDeterminateParoleEligibilityDate: LocalDate?
    get() {
      if (releaseDateCalculation.numberOfDaysToParoleEligibilityDate == null) {
        return null
      }
      return sentence.sentencedAt
        .plusDays(releaseDateCalculation.numberOfDaysToParoleEligibilityDate!!)
        .minusDays(1)
    }

  // Parole Eligibility Date (PED). This is only used for EDS, for SDS the PED is the release date.
  val extendedDeterminateParoleEligibilityDate: LocalDate?
    get() = unadjustedExtendedDeterminateParoleEligibilityDate?.plusDays(adjustments.adjustmentsForInitialRelease())

  val earlyReleaseSchemeEligibilityDate: LocalDate?
    get() {
      return breakdownByReleaseDateType[ReleaseDateType.ERSED]?.releaseDate
    }

  // only relevant to consecutive chains where the sentences do not all have the same sentencing date
  var ersedSnapshotPriorToLatestSentenceBeingImposedConsecutively: SentenceSnapshotCalculationBreakdown? = null

  // Licence Expiry Date (LED)
  var numberOfDaysToLicenceExpiryDate: Long = 0
  private var _licenceExpiryDate: LocalDate? = null
  var licenceExpiryDate: LocalDate?
    get() {
      return if (sentence.releaseDateTypes.getReleaseDateTypes().contains(ReleaseDateType.SLED)) {
        expiryDate
      } else {
        _licenceExpiryDate
      }
    }
    set(value) {
      _licenceExpiryDate = value
    }

  /*
   * This function will return the license expiry date at the point of initial release. If there was an immediate release and then a recall, more remand/tagged bail will be usable and therefore the license expiry will change, this returns the expiry before that change.
   */
  val licenceExpiryAtInitialRelease: LocalDate?
    get() {
      val adjustmentDaysForInitialRelease = adjustments.adjustmentsForInitialRelease()
      return if (adjustmentDaysForInitialRelease < 0 && abs(adjustmentDaysForInitialRelease) > numberOfDaysToDeterminateReleaseDate) {
        val unusedDays = abs(adjustmentDaysForInitialRelease) - numberOfDaysToDeterminateReleaseDate
        licenceExpiryDate?.plusDays(unusedDays)
      } else {
        licenceExpiryDate
      }
    }

  //  Home Detention Curfew Eligibility Date(HDCED)
  var numberOfDaysToHomeDetentionCurfewEligibilityDate: Long = 0
  var homeDetentionCurfewEligibilityDate: LocalDate? = null

  var breakdownByReleaseDateType: MutableMap<ReleaseDateType, ReleaseDateCalculationBreakdown> = mutableMapOf()

  // Notional Conditional Release Date (NCRD)
  var numberOfDaysToNotionalConditionalReleaseDate: Long = 0
  var notionalConditionalReleaseDate: LocalDate? = null

  var earlyTransferDate: LocalDate? = null
  var latestTransferDate: LocalDate? = null

  val releaseDate: LocalDate
    get() {
      return if (sentence.isRecall()) {
        adjustedPostRecallReleaseDate!!
      } else {
        adjustedDeterminateReleaseDate
      }
    }

  fun releaseDateDefaultedByCommencement(): LocalDate = if (sentence.isRecall()) {
    // PRRD is already adjusted for FTR56 commencement
    adjustedPostRecallReleaseDate!!
  } else {
    adjustedDeterminateReleaseDateDefaultedForApplicableSdsLegislation()
  }

  fun adjustedDeterminateReleaseDateDefaultedForApplicableSdsLegislation(): LocalDate {
    val applicableSdsLegislation = applicableSdsLegislation
    return if (applicableSdsLegislation != null && applicableSdsLegislation.earliestApplicableDate != null) {
      applicableSdsLegislation.legislation.applyDefaulting(
        adjustedDeterminateReleaseDateAndAwarded,
        applicableSdsLegislation.legislation.preLegislationSnapshotName?.let { releaseDateSnapshots[it] },
        applicableSdsLegislation.earliestApplicableDate,
      ).date
    } else {
      adjustedDeterminateReleaseDate
    }
  }

  val releaseDateWithoutDeductions: LocalDate
    get() {
      return adjustedUncappedDeterminateReleaseDate.plusDays(adjustments.deductions)
    }

  val expiryDate: LocalDate
    get() {
      return listOfNotNull(adjustedExpiryDate, sentence.sentencedAt, lastDayOfUal?.plusDays(1)).max()
    }
  var isReleaseDateConditional: Boolean = false

  fun createReleaseDateSnapshot(snapshotName: SnapshotName) {
    releaseDateSnapshots[snapshotName] = adjustedDeterminateReleaseDateAndAwarded
  }

  fun buildString(releaseDateTypes: List<ReleaseDateType>): String {
    val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    val expiryDateType = if (releaseDateTypes.contains(ReleaseDateType.SLED)) "SLED" else "SED"
    val releaseDateType = if (releaseDateTypes.contains(ReleaseDateType.ARD)) {
      "ARD"
    } else if (releaseDateTypes.contains(ReleaseDateType.CRD)) {
      "CRD"
    } else {
      "PED"
    }

    return "Sentence type: ${sentence.javaClass.name}\n" +
      "Date of $expiryDateType\t:\t${unadjustedExpiryDate.format(formatter)}\n" +
      "Number of days to $releaseDateType\t:\t${releaseDateCalculation.numberOfDaysToDeterminateReleaseDate}\n" +
      "Date of $releaseDateType\t:\t${unadjustedDeterminateReleaseDate.format(formatter)}\n" +
      "Adjustments ${adjustments}\n" +

      "Total number of days to Licence Expiry Date (LED)\t:\t${numberOfDaysToLicenceExpiryDate}\n" +
      "LED\t:\t${licenceExpiryDate?.format(formatter)}\n" +

      "Number of days to Non Parole Date (NPD)\t:\t${numberOfDaysToNonParoleDate}\n" +
      "Non Parole Date (NPD)\t:\t${nonParoleDate?.format(formatter)}\n" +

      "Number of days to Home Detention Curfew Eligibility Date (HDCED)\t:\t" +
      "${numberOfDaysToHomeDetentionCurfewEligibilityDate}\n" +
      "Home Detention Curfew Eligibility Date (HDCED)\t:\t" +
      "${homeDetentionCurfewEligibilityDate?.format(formatter)}\n" +
      "Effective $expiryDateType\t:\t${expiryDate.format(formatter)}\n" +
      "Effective $releaseDateType\t:\t${releaseDate.format(formatter)}\n"
  }
}
