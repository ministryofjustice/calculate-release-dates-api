package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.ErsedConfiguration
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.FTRLegislationConfiguration
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.LegislationName
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.PreLegislationCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.SDSLegislationConfiguration
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.ADDITIONAL_DAYS_AWARDED
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.RECALL_REMAND
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.RECALL_TAGGED_BAIL
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.REMAND
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.RESTORATION_OF_ADDITIONAL_DAYS_AWARDED
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.TAGGED_BAIL
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.AdjustmentType.UNLAWFULLY_AT_LARGE
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.ARD
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.CRD
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.ERSED
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.MTD
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.PED
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType.PRRD
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.TrancheName
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.AbstractSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Adjustments
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculableSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationOptions
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationOutput
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ERSLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ExternalMovement
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Offender
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceGroup
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.ImportantDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.SDSProgressionModelFinalDatesService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.WorkingDayService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.AwardedAdjustmentTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.ERSLegislationCommencementTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.ExternalMovementTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.FTR56TrancheTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.ProgressionModelSnapshotTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDS40SnapshotTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSLegislationAmendmentTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSLegislationCommencementTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSTrancheAllocationTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSTrancheRecalculationTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SentenceTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SimpleSnapshotTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.UALTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.ERSCommencementTimelineCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.ProgressionModelSnapshotTimelineCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.SDS40SnapshotTimelineCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.SDSTrancheRecalculationTimelineCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.SimpleSnapshotTimelineCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineAwardedAdjustmentCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineExternalMovementCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineFTR56TrancheCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineSDSLegislationAmendmentHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineSDSLegislationCommencementHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineSDSTrancheCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineSentenceCalculationHandler
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.handlers.TimelineUalAdjustmentCalculationHandler
import java.time.LocalDate

@Service
class BookingTimelineService(
  private val workingDayService: WorkingDayService,
  private val timelineCalculator: TimelineCalculator,
  private val timelineAwardedAdjustmentCalculationHandler: TimelineAwardedAdjustmentCalculationHandler,
  private val timelineSDSTrancheCalculationHandler: TimelineSDSTrancheCalculationHandler,
  private val timelineFTR56TrancheCalculationHandler: TimelineFTR56TrancheCalculationHandler,
  private val timelineSentenceCalculationHandler: TimelineSentenceCalculationHandler,
  private val timelineUalAdjustmentCalculationHandler: TimelineUalAdjustmentCalculationHandler,
  private val timelineExternalMovementCalculationHandler: TimelineExternalMovementCalculationHandler,
  private val sds40FinalDatesService: SDS40FinalDatesService,
  private val sdsProgressionModelFinalDatesService: SDSProgressionModelFinalDatesService,
  private val timelineSDSLegislationCommencementHandler: TimelineSDSLegislationCommencementHandler,
  private val timelineSDSLegislationAmendmentHandler: TimelineSDSLegislationAmendmentHandler,
  private val sdsLegislationConfiguration: SDSLegislationConfiguration,
  private val ftrLegislationConfiguration: FTRLegislationConfiguration,
  private val sds40SnapshotTimelineCalculationHandler: SDS40SnapshotTimelineCalculationHandler,
  private val progressionModelSnapshotTimelineCalculationHandler: ProgressionModelSnapshotTimelineCalculationHandler,
  private val sdsTrancheRecalculationTimelineCalculationHandler: SDSTrancheRecalculationTimelineCalculationHandler,
  private val simpleSnapshotTimelineCalculationHandler: SimpleSnapshotTimelineCalculationHandler,
  private val ersCommencementTimelineCalculationHandler: ERSCommencementTimelineCalculationHandler,
  private val featureToggles: FeatureToggles,
  private val ersedConfiguration: ErsedConfiguration,
) {

  fun calculate(
    sentences: List<AbstractSentence>,
    adjustments: Adjustments,
    offender: Offender,
    returnToCustodyDate: LocalDate?,
    options: CalculationOptions,
    externalMovements: List<ExternalMovement>,
  ): CalculationOutput {
    val futureData = TimelineFutureData(
      taggedBail = adjustments.getOrEmptyList(TAGGED_BAIL),
      remand = adjustments.getOrEmptyList(REMAND),
      recallTaggedBail = adjustments.getOrEmptyList(RECALL_TAGGED_BAIL),
      recallRemand = adjustments.getOrEmptyList(RECALL_REMAND),
      additional = adjustments.getOrEmptyList(ADDITIONAL_DAYS_AWARDED),
      restored = adjustments.getOrEmptyList(RESTORATION_OF_ADDITIONAL_DAYS_AWARDED),
      ual = adjustments.getOrEmptyList(UNLAWFULLY_AT_LARGE),
      sentences = sentences.sortedBy { it.sentencedAt },
    )

    val calculationsByDate = getCalculationsByDate(sentences, futureData, externalMovements)

    val earliestSentence = futureData.sentences.minBy { it.sentencedAt }

    val externalMovementTimeline = ExternalMovementTimeline(externalMovements)

    val timelineTrackingData = TimelineTrackingData(
      futureData = futureData,
      calculationsByDate = calculationsByDate,
      latestRelease = earliestSentence.sentencedAt to earliestSentence,
      returnToCustodyDate = returnToCustodyDate,
      offender = offender,
      options = options,
      externalMovements = externalMovementTimeline,
      originalAdjustments = adjustments,
    )

    calculationsByDate.forEach { (timelineCalculationDate, calculations) ->
      checkForReleasesAndLicenceExpiry(timelineCalculationDate, timelineTrackingData)

      val results = calculations.sortedBy { it.type.order }.map {
        when (it) {
          is SDSLegislationCommencementTimelineCalculationEvent -> timelineSDSLegislationCommencementHandler.handle(it, timelineTrackingData)
          is SDS40SnapshotTimelineCalculationEvent -> sds40SnapshotTimelineCalculationHandler.handle(it, timelineTrackingData)
          is ProgressionModelSnapshotTimelineCalculationEvent -> progressionModelSnapshotTimelineCalculationHandler.handle(it, timelineTrackingData)
          is SDSTrancheRecalculationTimelineCalculationEvent -> sdsTrancheRecalculationTimelineCalculationHandler.handle(it, timelineTrackingData)
          is SentenceTimelineCalculationEvent -> timelineSentenceCalculationHandler.handle(it, timelineTrackingData)
          is AwardedAdjustmentTimelineCalculationEvent -> timelineAwardedAdjustmentCalculationHandler.handle(it, timelineTrackingData)
          is UALTimelineCalculationEvent -> timelineUalAdjustmentCalculationHandler.handle(it, timelineTrackingData)
          is SDSTrancheAllocationTimelineCalculationEvent -> timelineSDSTrancheCalculationHandler.handle(it, timelineTrackingData)
          is FTR56TrancheTimelineCalculationEvent -> timelineFTR56TrancheCalculationHandler.handle(it, timelineTrackingData)
          is ExternalMovementTimelineCalculationEvent -> timelineExternalMovementCalculationHandler.handle(it, timelineTrackingData)
          is SDSLegislationAmendmentTimelineCalculationEvent -> timelineSDSLegislationAmendmentHandler.handle(it, timelineTrackingData)
          is SimpleSnapshotTimelineCalculationEvent -> simpleSnapshotTimelineCalculationHandler.handle(it, timelineTrackingData)
          is ERSLegislationCommencementTimelineCalculationEvent -> ersCommencementTimelineCalculationHandler.handle(it, timelineTrackingData)
        }
      }
      val anyCalculationRequired = results.any { it.requiresCalculation }
      val anySkipCalculation = results.any { it.skipCalculationForEntireDate }

      if (anyCalculationRequired && !anySkipCalculation) {
        calculateLatestCustodialRelease(timelineTrackingData)
      }
    }

    return calculateFinalReleaseDatesAfterTimeline(timelineTrackingData, adjustments)
  }

  private fun calculateFinalReleaseDatesAfterTimeline(
    timelineTrackingData: TimelineTrackingData,
    adjustments: Adjustments,
  ): CalculationOutput {
    with(timelineTrackingData) {
      if (currentSentenceGroup.isNotEmpty()) {
        releasedSentenceGroups.add(
          SentenceGroup(
            currentSentenceGroup.minOf { it.sentencedAt },
            latestRelease.first,
            currentSentenceGroup.toList(),
          ),
        )
        currentSentenceGroup.clear()
      }
      latestCalculation =
        timelineCalculator.getLatestCalculation(
          releasedSentenceGroups.map { it.sentences },
          offender,
          returnToCustodyDate,
          applicableErsLegislation,
        )

      val allSentences = releasedSentenceGroups.flatMap { it.sentences }
      // Whilst the timeline is walked, a copy of the release dates is saved on the day the Progression Model tranche starts.
      // Load that saved copy only when there is Progression Model tranche date
      val beforeProgressionCalc = if (applicableSdsLegislations.hasTrancheSet(LegislationName.SDS_PROGRESSION_MODEL) && SnapshotName.BEFORE_PROGRESSION_MODEL_TRANCHE in snapshots) {
        snapshots[SnapshotName.BEFORE_PROGRESSION_MODEL_TRANCHE]!!.result
      } else {
        null
      }
      if (beforeProgressionCalc != null) {
        val preLegislationCalculation = PreLegislationCalculation(beforeProgressionCalc, applicableSdsLegislations.getApplicableLegislation(LegislationName.SDS_PROGRESSION_MODEL)!!)
        latestCalculation = sdsProgressionModelFinalDatesService.applyFinalDates(latestCalculation, preLegislationCalculation)
      } else if (applicableSdsLegislations.hasTrancheSet(LegislationName.SDS_40) && SnapshotName.BEFORE_SDS40_TRANCHE in snapshots) {
        val preLegislationCalculation = PreLegislationCalculation(snapshots[SnapshotName.BEFORE_SDS40_TRANCHE]!!.result, applicableSdsLegislations.getApplicableLegislation(LegislationName.SDS_40)!!)
        latestCalculation = sds40FinalDatesService.applyFinalDates(latestCalculation, preLegislationCalculation, adjustments, allSentences)
      }

      val sds40TrancheName = timelineTrackingData.trancheAllocationByLegislationName[LegislationName.SDS_40] ?: TrancheName.TRANCHE_0
      val onlyTheBreakdownsForFinalReleaseDates = latestCalculation.breakdownByReleaseDateType.filter { (key, _) -> key in latestCalculation.dates }
      return CalculationOutput(
        releasedSentenceGroups.flatMap { it.sentences },
        releasedSentenceGroups,
        latestCalculation.copy(
          trancheAllocationByLegislationName = timelineTrackingData.trancheAllocationByLegislationName,
          sdsEarlyReleaseTranche = sds40TrancheName,
          sdsEarlyReleaseAllocatedTranche = sds40TrancheName,
          affectedBySds40 = onlyTheBreakdownsForFinalReleaseDates.values.any { it.affectedBySdsLegislation?.sds40 == true },
          affectedByProgressionModel = affectedByProgressionModel(
            directlyAffected = onlyTheBreakdownsForFinalReleaseDates.values.any { it.affectedBySdsLegislation?.progressionModel == true },
            beforeProgressionCalc = beforeProgressionCalc,
            finalCalc = latestCalculation,
            progressionModelTrancheDate = applicableSdsLegislations.getApplicableLegislation(LegislationName.SDS_PROGRESSION_MODEL)?.earliestApplicableDate,
            sentencedAtDates = allSentences.flatMap { it.sentenceParts() }.map { it.sentencedAt },
            adjustments = originalAdjustments,
          ),
        ),
      )
    }
  }

  fun affectedByProgressionModel(
    directlyAffected: Boolean,
    beforeProgressionCalc: CalculationResult?,
    finalCalc: CalculationResult,
    progressionModelTrancheDate: LocalDate?,
    sentencedAtDates: List<LocalDate>,
    adjustments: Adjustments,
  ): Boolean? {
    if (directlyAffected) return true
    if (beforeProgressionCalc == null || progressionModelTrancheDate == null) return false
    if (!releaseOutcomeChanged(beforeProgressionCalc, finalCalc)) return false // AC1 and AC2
    if (sentencedAtDates.any { it.isAfter(progressionModelTrancheDate) }) return null // AC3.1
    if (hasAdjustmentsAfterCalc(progressionModelTrancheDate, adjustments)) return null // AC3

    return true
  }

  private fun releaseOutcomeChanged(before: CalculationResult, finalCalc: CalculationResult): Boolean = effectiveRelease(before) != effectiveRelease(finalCalc) ||
    setOf(CRD, ARD, PED, ERSED).any { before.dates[it] != finalCalc.dates[it] }

  private fun effectiveRelease(result: CalculationResult): Map.Entry<ReleaseDateType, LocalDate>? = result.dates
    .filterKeys { it in setOf(CRD, ARD, PRRD, MTD) } // AC1
    .maxByOrNull { it.value }

  private fun hasAdjustmentsAfterCalc(trancheDate: LocalDate, adjustments: Adjustments): Boolean = setOf(
    ADDITIONAL_DAYS_AWARDED,
    RESTORATION_OF_ADDITIONAL_DAYS_AWARDED,
    UNLAWFULLY_AT_LARGE,
  ).flatMap { adjustments.getOrEmptyList(it) }
    .any { it.appliesToSentencesFrom.isAfter(trancheDate) || it.fromDate?.isAfter(trancheDate) == true }

  private fun calculateLatestCustodialRelease(timelineTrackingData: TimelineTrackingData) {
    with(timelineTrackingData) {
      if (currentSentenceGroup.isNotEmpty()) {
        val latestReleaseSentence = currentSentenceGroup.maxBy { it.sentenceCalculation.adjustedDeterminateReleaseDate }
        val applicableSdsLegislation = latestReleaseSentence.sentenceCalculation.applicableSdsLegislation
        val adjustedDeterminateReleaseDate = latestReleaseSentence.sentenceCalculation.adjustedDeterminateReleaseDate
        val releaseDate = if (applicableSdsLegislation != null && applicableSdsLegislation.earliestApplicableDate != null) {
          applicableSdsLegislation.legislation.applyDefaulting(adjustedDeterminateReleaseDate, applicableSdsLegislation.earliestApplicableDate, latestReleaseSentence.sentenceCalculation.adjustments.awardedDuringCustody).date
        } else {
          adjustedDeterminateReleaseDate
        }
        latestRelease = maxOf(latestReleaseSentence.sentencedAt, workingDayService.previousWorkingDay(releaseDate).date) to latestReleaseSentence
      }
    }
  }

  private fun checkForReleasesAndLicenceExpiry(date: LocalDate, timelineTrackingData: TimelineTrackingData) {
    with(timelineTrackingData) {
      if (date.isAfter(latestRelease.first)) {
        if (currentSentenceGroup.isNotEmpty()) {
          // Release has happened. do extraction here.
          releasedSentenceGroups.add(
            SentenceGroup(
              currentSentenceGroup.minOf { it.sentencedAt },
              latestRelease.first,
              currentSentenceGroup.toList(),
            ),
          )
          currentSentenceGroup.forEach {
            if (it.sentenceCalculation.licenceExpiryAtInitialRelease?.isAfter(date) == true) {
              licenceSentences.add(it)
            }
          }
          currentSentenceGroup.clear()
        }
        latestCalculation = timelineCalculator.getLatestCalculation(releasedSentenceGroups.map { it.sentences }, offender, returnToCustodyDate, applicableErsLegislation)
      }
      if (licenceSentences.isNotEmpty()) {
        val sentencesThatHaveExpired = licenceSentences.filter { date.isAfter(it.sentenceCalculation.licenceExpiryAtInitialRelease) }
        licenceSentences.removeAll(sentencesThatHaveExpired)
        expiredLicenceSentences.addAll(sentencesThatHaveExpired)
      }
    }
  }

  private fun getCalculationsByDate(sentences: List<CalculableSentence>, futureData: TimelineFutureData, externalMovements: List<ExternalMovement>): Map<LocalDate, List<TimelineCalculationEvent>> {
    val sentenceParts = sentences.flatMap { it.sentenceParts() }
    return (
      sentenceParts.flatMap { part ->
        listOfNotNull(
          if (part.consecutiveSentenceUUIDs.isNotEmpty()) SimpleSnapshotTimelineCalculationEvent(part.sentencedAt, SnapshotName.BEFORE_IMPOSING_SENTENCE_CONSECUTIVELY) else null,
          SentenceTimelineCalculationEvent(part.sentencedAt),
        )
      } +
        futureData.additional.map { AwardedAdjustmentTimelineCalculationEvent(it.appliesToSentencesFrom, TimelineCalculationType.ADDITIONAL_DAYS) } +
        futureData.restored.map { AwardedAdjustmentTimelineCalculationEvent(it.appliesToSentencesFrom, TimelineCalculationType.RESTORATION_DAYS) } +
        futureData.ual.map { UALTimelineCalculationEvent(it.appliesToSentencesFrom) } +
        sdsLegislationConfiguration.all().flatMap { legislation -> legislation.requiredTimelineCalculations() } +
        ftrLegislationConfiguration.ftr56Legislation.requiredTimelineCalculations() +
        externalMovements.map { ExternalMovementTimelineCalculationEvent(it.movementDate) } +
        listOfNotNull(
          ERSLegislationCommencementTimelineCalculationEvent(ImportantDates.ERS30_COMMENCEMENT_DATE, ERSLegislation.ERS30),
          if (featureToggles.ersZeroEnabled) ERSLegislationCommencementTimelineCalculationEvent(ersedConfiguration.ersZeroCommencementDate, ERSLegislation.ERS_ZERO) else null,
        )
      )
      .sortedBy { it.date }
      .distinct()
      .groupBy { it.date }
  }

  companion object {
    val log: Logger = LoggerFactory.getLogger(this::class.java)
  }
}
