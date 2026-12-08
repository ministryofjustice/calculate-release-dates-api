package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.DefaultingOutcome
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.PreLegislationCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.SDSLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.HDCED
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.DateAndAwarded

@Service
class SDSProgressionModelFinalDatesService {

  fun applyFinalDates(
    earlyReleaseCalculation: CalculationResult,
    preLegislationCalculation: PreLegislationCalculation,
  ): CalculationResult {
    val standardReleaseCalculation = preLegislationCalculation.beforeLegislationAppliedCalculationResult
    val earliestApplicableDate = preLegislationCalculation.legislationApplied.earliestApplicableDate
    val legislation = preLegislationCalculation.legislationApplied.legislation
    require(legislation is SDSLegislation.ProgressionModelLegislation) { "Using progression model defaulting rules for non-progression model legislation" }

    // default to the early release dates for when there is no applicable tranche or further adjustment of dates required
    val mergedDates = earlyReleaseCalculation.dates.toMutableMap()
    val mergedBreakdown = earlyReleaseCalculation.breakdownByReleaseDateType.toMutableMap()

    /*
     * use the standard release date for HDC to support the operational recalculation period where progression model will
     * be enabled but offenders can still be released on their HDCs calculated at 40% or 50% before commencement. Once
     * progression model has commenced, calculation of HDC will be disabled for adult sentences.
     */
    standardReleaseCalculation.dates[HDCED]?.let { mergedDates[HDCED] = it }
    standardReleaseCalculation.breakdownByReleaseDateType[HDCED]?.let { mergedBreakdown[HDCED] = it }

    if (earliestApplicableDate != null) {
      DATE_TYPES_TO_ADJUST_TO_COMMENCEMENT_DATE.forEach { releaseDateType ->
        val early = earlyReleaseCalculation.dates[releaseDateType]
        val standard = standardReleaseCalculation.dates[releaseDateType]

        val earlyAwarded = early?.let { getAwardedDaysForReleaseDateType(releaseDateType, earlyReleaseCalculation, "post") } ?: 0
        val standardAwarded = standard?.let { getAwardedDaysForReleaseDateType(releaseDateType, standardReleaseCalculation, "pre") } ?: 0

        if (early != null) {
          val defaultingResult = legislation.applyDefaulting(DateAndAwarded(early, earlyAwarded), standard?.let { DateAndAwarded(it, standardAwarded) }, earliestApplicableDate)
          when (defaultingResult.outcome) {
            DefaultingOutcome.DEFAULTED_TO_EARLIEST_APPLICABLE_DATE -> {
              mergedDates[releaseDateType] = defaultingResult.date
              earlyReleaseCalculation.breakdownByReleaseDateType[releaseDateType]?.let { earlyBreakdown ->
                mergedBreakdown[releaseDateType] = earlyBreakdown.copy(
                  releaseDate = defaultingResult.date,
                )
              }
            }
            DefaultingOutcome.RETAINED_PRE_LEGISLATION_DATE -> {
              mergedDates[releaseDateType] = standard!!
              standardReleaseCalculation.breakdownByReleaseDateType[releaseDateType]?.let { standardBreakdown -> mergedBreakdown[releaseDateType] = standardBreakdown }
            }
            DefaultingOutcome.RETAINED_POST_LEGISLATION_DATE -> {
              mergedDates[releaseDateType] = early
              earlyReleaseCalculation.breakdownByReleaseDateType[releaseDateType]?.let { earlyBreakdown -> mergedBreakdown[releaseDateType] = earlyBreakdown }
            }
          }
        } else if (standard != null && standard.minusDays(standardAwarded).isBefore(earliestApplicableDate)) {
          // if we only generated the date prior to PM taking effect, but it was also in the past (excluding ADAs) at the tranche date then we can retain it
          mergedDates[releaseDateType] = standard
          standardReleaseCalculation.breakdownByReleaseDateType[releaseDateType]?.let { standardBreakdown -> mergedBreakdown[releaseDateType] = standardBreakdown }
        }
      }
    }

    return CalculationResult(
      dates = mergedDates,
      breakdownByReleaseDateType = mergedBreakdown,
      otherDates = earlyReleaseCalculation.otherDates,
      effectiveSentenceLength = earlyReleaseCalculation.effectiveSentenceLength,
      sentencesImpactingFinalReleaseDate = earlyReleaseCalculation.sentencesImpactingFinalReleaseDate,
    )
  }

  private fun getAwardedDaysForReleaseDateType(releaseDateType: ReleaseDateType, calculation: CalculationResult, preOrPost: String): Long = requireNotNull(calculation.breakdownByReleaseDateType[releaseDateType]?.appliedAdjustments?.awarded) { "Awarded days for the $preOrPost-PM calculation for release date type ${releaseDateType.name} not found" }

  companion object {
    // although a CRD may have previously been an ARD it should not be subject to progression model defaulting so we don't need to worry about comparing the two types.
    private val DATE_TYPES_TO_ADJUST_TO_COMMENCEMENT_DATE = listOf(
      ReleaseDateType.CRD,
      ReleaseDateType.PED,
      ReleaseDateType.ERSED,
    )
  }
}
