package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers

import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.ErsedConfiguration
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceAdjustments
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Term
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.AwardedAdjustmentTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculator
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineHandleResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineTrackingData
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.util.isAfterOrEqualTo

@Service
class TimelineAwardedAdjustmentCalculationHandler(
  timelineCalculator: TimelineCalculator,
  private val ersedConfiguration: ErsedConfiguration,
) : TimelineCalculationHandler<AwardedAdjustmentTimelineCalculationEvent>(timelineCalculator) {
  override fun handle(event: AwardedAdjustmentTimelineCalculationEvent, timelineTrackingData: TimelineTrackingData): TimelineHandleResult {
    with(timelineTrackingData) {
      val adas = futureData.additional.filter { it.appliesToSentencesFrom == event.date }
      val adaDays = adas.map { it.numberOfDays }.reduceOrNull { acc, it -> acc + it }?.toLong() ?: 0L
      val radas = futureData.restored.filter { it.appliesToSentencesFrom == event.date }
      val radaDays = radas.map { it.numberOfDays }.reduceOrNull { acc, it -> acc + it }?.toLong() ?: 0L

      // we might have FTR concurrent with other sentences so all FTR before the event date should have the ADAs applied
      // regardless of whether there are sentences in the current sentence group
      val ftrSentences = licenceSentences.filter { it.recallType?.isFixedTermRecall == true }
      val appliedSomeAwardedAfterDeterminateRelease = if (ftrSentences.isNotEmpty() && event.date.isAfterOrEqualTo(timelineTrackingData.returnToCustodyDate!!)) {
        timelineCalculator.setAdjustments(
          ftrSentences,
          SentenceAdjustments(
            awardedAfterDeterminateRelease = adaDays - radaDays,
          ),
        )
        true
      } else {
        false
      }

      val latestReleaseSentence = currentSentenceGroup.filterNot { it is Term }.maxByOrNull { it.sentenceCalculation.adjustedDeterminateReleaseDateDefaultedForApplicableSdsLegislation() }
      val maxReleaseNonTermRelease = latestReleaseSentence?.sentenceCalculation?.adjustedDeterminateReleaseDateDefaultedForApplicableSdsLegislation()
      val appliedSomeAwardedDuringCustody = if (maxReleaseNonTermRelease != null && maxReleaseNonTermRelease.isAfterOrEqualTo(event.date)) {
        timelineCalculator.setAdjustments(
          currentSentenceGroup,
          SentenceAdjustments(
            awardedDuringCustody = adaDays - radaDays,
            awardedDuringCustodyPriorToErsZero = if (event.date.isBefore(ersedConfiguration.ersZeroCommencementDate)) adaDays - radaDays else 0,
          ),
        )
        true
      } else {
        false
      }

      if (currentSentenceGroup.isEmpty() && licenceSentences.none { it.isRecall() }) {
        // This is a PADA. No calculation required. Set value here to be applied to later sentences.
        padas += adaDays - radaDays
        padasPriorToErsZero += if (event.date.isBefore(ersedConfiguration.ersZeroCommencementDate)) adaDays - radaDays else 0
      }

      futureData.additional -= adas
      futureData.restored -= radas

      return TimelineHandleResult(requiresCalculation = appliedSomeAwardedDuringCustody || appliedSomeAwardedAfterDeterminateRelease)
    }
  }
}
