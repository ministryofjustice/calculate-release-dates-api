package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers

import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.ErsedConfiguration
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.AbstractSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculableSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationTrigger
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ConsecutiveSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceAdjustments
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceSnapshotCalculationBreakdown
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.StandardDeterminateSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.UnadjustedReleaseDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.sentence.SentenceCombinationService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SentenceTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculator
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineHandleResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineTrackingData
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.util.getSentencePartIdentifiers
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.util.isAfterOrEqualTo
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Service
class TimelineSentenceCalculationHandler(
  timelineCalculator: TimelineCalculator,
  private val sentenceCombinationService: SentenceCombinationService,
  private val ersedConfiguration: ErsedConfiguration,
) : TimelineCalculationHandler<SentenceTimelineCalculationEvent>(timelineCalculator) {

  override fun handle(
    event: SentenceTimelineCalculationEvent,
    timelineTrackingData: TimelineTrackingData,
  ): TimelineHandleResult {
    with(timelineTrackingData) {
      val existingAdjustments =
        currentSentenceGroup.maxByOrNull { it.sentenceCalculation.adjustments.totalAdjustmentDays() }?.sentenceCalculation?.adjustments ?: SentenceAdjustments()

      val newlySentenced = futureData.sentences.filter { it.sentencedAt == event.date }
      val (servedAdas, servedAdasPriorToErsZero) = if (newlySentencedIsConsecutiveToAnyExistingSentences(timelineTrackingData, newlySentenced)) {
        0L to 0L
      } else {
        findServedAdas(event.date, currentSentenceGroup, latestRelease)
      }

      futureData.sentences -= newlySentenced

      val sentencesBeforeCombining = currentSentenceGroup.toList() + newlySentenced
      val sentencesAfterCombining = sentenceCombinationService.getSentencesToCalculate(sentencesBeforeCombining, offender)
      val combinedSentencesWhichHaveNewParts = sentencesAfterCombining.filter { it.sentenceParts().any { part -> newlySentenced.contains(part) } }
      val unchangedByCombiningSentences = currentSentenceGroup.filter { original ->
        sentencesAfterCombining.any { after -> after.getSentencePartIdentifiers() == original.getSentencePartIdentifiers() }
      }
      currentSentenceGroup.clear()
      currentSentenceGroup.addAll(combinedSentencesWhichHaveNewParts)
      currentSentenceGroup.addAll(unchangedByCombiningSentences)
      currentSentenceGroup.apply { sortWith(compareBy { it.sentencedAt }) }

      initialiseReleaseMultipliersForNewSDSParts(newlySentenced, timelineTrackingData)

      initialiseCalculationForNewSentences(event.date, timelineTrackingData, combinedSentencesWhichHaveNewParts)

      shareAdjustmentsFromExistingCustodialSentencesToNewlySentenced(combinedSentencesWhichHaveNewParts, existingAdjustments, servedAdas, servedAdasPriorToErsZero)

      applyUalToCombinedSentences(combinedSentencesWhichHaveNewParts, sentencesBeforeCombining)

      shareDeductionsThatAreApplicableToThisSentenceDate(event.date, timelineTrackingData)

      populatePriorEligibilityDatesForConsecutiveChains(combinedSentencesWhichHaveNewParts, sentencesBeforeCombining, event.date)
    }
    return TimelineHandleResult()
  }

  /**
   * On the sentence date for this sentence there may be multiple applicable legislations in effect so lookup the relevant sentence for each part.
   * As more legislation comes into effect the release multipliers will be overridden a the sentence part level.
   */
  private fun initialiseReleaseMultipliersForNewSDSParts(newlySentenced: List<AbstractSentence>, timelineTrackingData: TimelineTrackingData) {
    with(timelineTrackingData) {
      newlySentenced
        .flatMap { it.sentenceParts() }
        .mapNotNull { part -> part as? StandardDeterminateSentence }
        .onEach { sdsPart ->
          val applicableSdsLegislation = applicableSdsLegislations.legislationByCommencementDate()
            .find { (legislation, _) -> legislation.appliesToSentence(sdsPart) }?.legislation
          sdsPart.releaseMultiplier = applicableSdsLegislation?.releaseMultiplier?.get(sdsPart.identificationTrack)
        }
    }
  }

  private fun newlySentencedIsConsecutiveToAnyExistingSentences(timelineTrackingData: TimelineTrackingData, newlySentenced: List<AbstractSentence>): Boolean {
    with(timelineTrackingData) {
      return newlySentenced.any { new ->
        new.consecutiveSentenceUUIDs.isNotEmpty() &&
          currentSentenceGroup.any { existing ->
            existing.sentenceParts().map { it.identifier }.contains(new.consecutiveSentenceUUIDs[0])
          }
      }
    }
  }

  private fun initialiseCalculationForNewSentences(timelineCalculationDate: LocalDate, timelineTrackingData: TimelineTrackingData, newSentencesToCalculate: List<CalculableSentence>) {
    with(timelineTrackingData) {
      newSentencesToCalculate.forEach { sentence ->
        // Find the latest applicable legislation at the consecutive or single sentence level so that tranche defaulting
        // occurs correctly even if the sentence parts might have different legislation applied. If it was sentenced on or
        // after commencement then tranche defaulting should not be applied.
        val applicableSdsLegislation = applicableSdsLegislations.legislationByCommencementDate()
          .find { (legislation, _) -> sentence.sentenceParts().any { part -> legislation.appliesToSentence(part) } }
          ?.let {
            if (it.earliestApplicableDate != null && timelineCalculationDate.isAfterOrEqualTo(it.legislation.commencementDate())) {
              it.copy(earliestApplicableDate = null)
            } else {
              it
            }
          }

        sentence.sentenceCalculation = SentenceCalculation(
          UnadjustedReleaseDate(
            sentence,
            CalculationTrigger(
              timelineCalculationDate,
              applicableFtrLegislation?.legislation?.isFTR56Supported() == true,
            ),
          ),
          SentenceAdjustments(),
          calculateErsed = options.calculateErsed,
        )
        sentence.sentenceCalculation.applicableFtrLegislation = applicableFtrLegislation
        sentence.sentenceCalculation.applicableSdsLegislation = applicableSdsLegislation
        applicableSdsLegislation?.legislation?.modifyConditionalReleaseAndReleaseDateTypes(sentence)
      }
    }
  }

  private fun shareDeductionsThatAreApplicableToThisSentenceDate(
    timelineCalculationDate: LocalDate,
    timelineTrackingData: TimelineTrackingData,
  ) {
    with(timelineTrackingData) {
      val taggedBail = futureData.taggedBail.filter { it.appliesToSentencesFrom == timelineCalculationDate }
      val remand = futureData.remand.filter { it.appliesToSentencesFrom == timelineCalculationDate }
      val recallTaggedBail = futureData.recallTaggedBail.filter { it.appliesToSentencesFrom == timelineCalculationDate }
      val recallRemand = futureData.recallRemand.filter { it.appliesToSentencesFrom == timelineCalculationDate }
      timelineCalculator.setAdjustments(
        currentSentenceGroup,
        SentenceAdjustments(
          taggedBail = taggedBail.map { it.numberOfDays }.reduceOrNull { acc, it -> acc + it }?.toLong() ?: 0L,
          remand = remand.map { it.numberOfDays }.reduceOrNull { acc, it -> acc + it }?.toLong() ?: 0L,
          recallTaggedBail = recallTaggedBail.map { it.numberOfDays }.reduceOrNull { acc, it -> acc + it }?.toLong()
            ?: 0L,
          recallRemand = recallRemand.map { it.numberOfDays }.reduceOrNull { acc, it -> acc + it }?.toLong() ?: 0L,
          awardedDuringCustody = padas,
          awardedDuringCustodyPriorToErsZero = padasPriorToErsZero,
        ),
      )

      padas = 0
      padasPriorToErsZero = 0
      futureData.taggedBail -= taggedBail
      futureData.remand -= remand
      futureData.recallTaggedBail -= recallTaggedBail
      futureData.recallRemand -= recallRemand
    }
  }

  private fun shareAdjustmentsFromExistingCustodialSentencesToNewlySentenced(
    newSentencesToCalculate: List<CalculableSentence>,
    existingAdjustments: SentenceAdjustments,
    servedAdas: Long,
    servedAdasPriorToErsZero: Long,
  ) {
    timelineCalculator.setAdjustments(
      newSentencesToCalculate,
      SentenceAdjustments(
        taggedBail = existingAdjustments.taggedBail,
        remand = existingAdjustments.remand,
        recallRemand = existingAdjustments.recallRemand,
        recallTaggedBail = existingAdjustments.recallTaggedBail,
        awardedDuringCustody = existingAdjustments.awardedDuringCustody,
        awardedDuringCustodyPriorToErsZero = existingAdjustments.awardedDuringCustodyPriorToErsZero,
        servedAdaDays = existingAdjustments.servedAdaDays + servedAdas,
        servedAdaDaysPriorToErsZero = existingAdjustments.servedAdaDaysPriorToErsZero + servedAdasPriorToErsZero,
      ),
    )
  }

  // Previous UAL does not apply to new sentences. However if the new sentence is part of a consec chain that already has UAL, it needs to be applied.
  private fun applyUalToCombinedSentences(
    newSentencesToCalculate: List<CalculableSentence>,
    sentencesBeforeCombining: List<CalculableSentence>,
  ) {
    newSentencesToCalculate.filter { it.sentenceParts().size > 1 }
      .forEach { combined ->
        val matchingSentenceBeforeMerging = sentencesBeforeCombining.find { it.sentenceParts().any { part -> combined.sentenceParts().contains(part) } }
        if (matchingSentenceBeforeMerging != null && matchingSentenceBeforeMerging.isCalculationInitialised()) {
          val ualAdjustments = matchingSentenceBeforeMerging.sentenceCalculation.adjustments
          timelineCalculator.setAdjustments(
            listOf(combined),
            SentenceAdjustments(
              ualDuringCustody = ualAdjustments.ualDuringCustody,
            ),
          )
        }
      }
  }

  private fun findServedAdas(
    sentenceDate: LocalDate,
    custodialSentences: MutableList<CalculableSentence>,
    latestRelease: Pair<LocalDate, CalculableSentence>,
  ): Pair<Long, Long> {
    if (latestRelease.second.isCalculationInitialised()) {
      val adasAppliedToPreviousDeterminateRelease = latestRelease.second.sentenceCalculation.adjustments.awardedDuringCustody - latestRelease.second.sentenceCalculation.adjustments.servedAdaDays - latestRelease.second.sentenceCalculation.adjustments.unusedAdaDays
      val previousReleaseWithoutAdas = latestRelease.second.sentenceCalculation.adjustedDeterminateReleaseDateDefaultedForApplicableSdsLegislation().minusDays(adasAppliedToPreviousDeterminateRelease)
      if (custodialSentences.isNotEmpty() && sentenceDate.isAfter(previousReleaseWithoutAdas)) {
        val servedAdas = ChronoUnit.DAYS.between(previousReleaseWithoutAdas, sentenceDate) - 1
        val servedAdasPriorToErsZero = if (latestRelease.first.isBefore(ersedConfiguration.ersZeroCommencementDate)) servedAdas else 0
        return servedAdas to servedAdasPriorToErsZero
      }
    }
    return 0L to 0L
  }

  private fun populatePriorEligibilityDatesForConsecutiveChains(
    combinedSentencesWhichHaveNewParts: List<CalculableSentence>,
    sentencesBeforeCombining: List<CalculableSentence>,
    timelineCalculationDate: LocalDate,
  ) {
    combinedSentencesWhichHaveNewParts
      .filterIsInstance<ConsecutiveSentence>()
      .filter { consecutiveSentence -> consecutiveSentence.sentenceParts().any { it.sentencedAt != timelineCalculationDate } } // if all sentenced today there will be no previous calculation
      .mapNotNull { newSentence ->
        val lastPartBeforeToday = newSentence.sentenceParts()
          .filterNot { it.sentencedAt == timelineCalculationDate }
          .maxBy { it.sentencedAt }
        val previousChainOrSingleSentence = sentencesBeforeCombining.find { og -> og.sentenceParts().any { part -> part.getSentencePartIdentifiers() == lastPartBeforeToday.getSentencePartIdentifiers() } }
        previousChainOrSingleSentence?.let { it to newSentence }
      }
      .onEach { (previousChainOrSingleSentence, newSentence) ->
        if (previousChainOrSingleSentence.sentenceCalculation.earlyReleaseSchemeEligibilityDate != null) {
          newSentence.sentenceCalculation.ersedSnapshotPriorToLatestSentenceBeingImposedConsecutively = previousChainOrSingleSentence.sentenceCalculation.breakdownByReleaseDateType[ReleaseDateType.ERSED]?.let {
            SentenceSnapshotCalculationBreakdown(timelineCalculationDate, it, newSentence.sentenceCalculation.adjustments.awardedDuringCustodyPriorToErsZero - newSentence.sentenceCalculation.adjustments.servedAdaDaysPriorToErsZero)
          }
        }
      }
  }
}
