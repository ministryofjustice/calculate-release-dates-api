package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config

import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.SDSTrancheSelectionStrategy.SDS40TrancheSelectionStrategy
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config.SDSTrancheSelectionStrategy.SDSProgressionModelTrancheSelectionStrategy
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.SentenceIdentificationTrack
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.AbstractSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculableSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.DateAndAwarded
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ExternalMovementReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.StandardDeterminateSentence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.ImportantDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.ReleaseMultiplier
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.ExternalMovementTimeline
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.SnapshotName
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.ProgressionModelSnapshotTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDS40SnapshotTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSLegislationAmendmentTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSLegislationCommencementTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSTrancheAllocationTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineCalculationEvent.SDSTrancheRecalculationTimelineCalculationEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.timeline.TimelineTrackingData
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.util.isAfterOrEqualTo
import java.time.LocalDate
import java.time.temporal.ChronoUnit

sealed interface SDSLegislation : Legislation {
  val releaseMultiplier: Map<SentenceIdentificationTrack, ReleaseMultiplier>
  val filter: EarlyReleaseSentenceFilter
  val preLegislationSnapshotName: SnapshotName?

  fun requiredTimelineCalculations(): List<TimelineCalculationEvent> = listOf(SDSLegislationCommencementTimelineCalculationEvent(commencementDate(), legislation = this))

  fun appliesToSentence(part: AbstractSentence) = filter.isIncluded(part)

  fun applyDefaulting(postLegislationDateAndAwarded: DateAndAwarded, preLegislationDateAndAwarded: DateAndAwarded?, earliestApplicableDate: LocalDate?): DefaultingResult = if (earliestApplicableDate != null && earliestApplicableDate.isAfter(postLegislationDateAndAwarded.date)) {
    DefaultingResult(earliestApplicableDate, DefaultingOutcome.DEFAULTED_TO_EARLIEST_APPLICABLE_DATE)
  } else {
    DefaultingResult(postLegislationDateAndAwarded.date, DefaultingOutcome.RETAINED_POST_LEGISLATION_DATE)
  }

  fun modifyConditionalReleaseAndReleaseDateTypes(sentence: CalculableSentence) = Unit

  data class DefaultSDSLegislation(
    override val releaseMultiplier: Map<SentenceIdentificationTrack, ReleaseMultiplier>,
    override val filter: EarlyReleaseSentenceFilter,
  ) : SDSLegislation {
    override val legislationName = LegislationName.SDS_DEFAULT
    override val preLegislationSnapshotName = null

    override fun commencementDate(): LocalDate = LocalDate.MIN
  }

  data class SDS40Legislation(
    override val tranches: List<TrancheConfiguration>,
    override val releaseMultiplier: Map<SentenceIdentificationTrack, ReleaseMultiplier>,
    override val filter: EarlyReleaseSentenceFilter,
  ) : SDSLegislationWithTranches {
    override val legislationName = LegislationName.SDS_40
    override val preLegislationSnapshotName = SnapshotName.BEFORE_SDS40_TRANCHE
    override val trancheSelectionStrategy: SDSTrancheSelectionStrategy = SDS40TrancheSelectionStrategy()

    override fun requiredTimelineCalculations(): List<TimelineCalculationEvent> = super.requiredTimelineCalculations() + tranches.flatMap { tranche ->
      listOf(
        SDSTrancheAllocationTimelineCalculationEvent(tranche.date, legislation = this, tranche),
        SDS40SnapshotTimelineCalculationEvent(tranche.date, legislation = this, tranche),
        SDSTrancheRecalculationTimelineCalculationEvent(tranche.date, legislation = this, tranche),
      )
    }

    override fun commencementDate(): LocalDate = tranches.minOf { it.date }

    override fun anyReasonTheTrancheCannotApply(
      allocatedTranche: TrancheConfiguration,
      timelineTrackingData: TimelineTrackingData,
    ): Boolean = isOutOfCustodyAtAllocatedTrancheDate(allocatedTranche.date, timelineTrackingData.externalMovements, timelineTrackingData.previousUalPeriods)

    private fun isOutOfCustodyAtAllocatedTrancheDate(allocatedTrancheDate: LocalDate, externalMovements: ExternalMovementTimeline, previousUalPeriods: MutableList<Pair<LocalDate, LocalDate>>): Boolean {
      // If this is a recall or historical calculation for a booking where they defaulted to the tranche date then there will be a CRD release on the tranche date
      val outOfCustodyStatus = externalMovements.statusBeforeDate(allocatedTrancheDate)
      if (outOfCustodyStatus != null) {
        // They are out of prison. The following code checking for any exemptions to that.

        // If they were a HDC, ERS or ECSL release then they should not be early released.
        if (listOf(ExternalMovementReason.HDC, ExternalMovementReason.ERS, ExternalMovementReason.ECSL).contains(outOfCustodyStatus.release.movementReason)) {
          return true
        }

        // If the person was UAL at tranche commencement then they are subject to early release.
        return previousUalPeriods.none {
          it.first.isBefore(allocatedTrancheDate) && it.second.isAfterOrEqualTo(allocatedTrancheDate)
        }
      }
      return false
    }

    override fun isSentenceSubjectToTraches(sentence: CalculableSentence) = this.releaseMultiplier.keys.contains(sentence.identificationTrack)
  }

  data class SDS40AdditionalExcludedOffencesLegislation(
    val commencementDate: LocalDate,
    override val releaseMultiplier: Map<SentenceIdentificationTrack, ReleaseMultiplier>,
    override val filter: EarlyReleaseSentenceFilter,
  ) : SDSLegislation {
    override val legislationName = LegislationName.SDS_40_ADDITIONAL_EXCLUDED_OFFENCES
    override val preLegislationSnapshotName = null

    override fun commencementDate(): LocalDate = commencementDate

    override fun requiredTimelineCalculations(): List<TimelineCalculationEvent> = super.requiredTimelineCalculations() + SDSLegislationAmendmentTimelineCalculationEvent(commencementDate, legislation = this)
  }

  data class ProgressionModelLegislation(
    override val tranches: List<TrancheConfiguration>,
    override val releaseMultiplier: Map<SentenceIdentificationTrack, ReleaseMultiplier>,
  ) : SDSLegislationWithTranches {
    override val filter: EarlyReleaseSentenceFilter = EarlyReleaseSentenceFilter.SDS_PROGRESSION_MODEL
    override val legislationName = LegislationName.SDS_PROGRESSION_MODEL
    override val preLegislationSnapshotName = SnapshotName.BEFORE_PROGRESSION_MODEL_TRANCHE
    override val trancheSelectionStrategy: SDSTrancheSelectionStrategy = SDSProgressionModelTrancheSelectionStrategy()

    override fun requiredTimelineCalculations(): List<TimelineCalculationEvent> = super.requiredTimelineCalculations() + tranches.flatMap { tranche ->
      listOf(
        SDSTrancheAllocationTimelineCalculationEvent(tranche.date, legislation = this, tranche),
        ProgressionModelSnapshotTimelineCalculationEvent(tranche.date, legislation = this),
        SDSTrancheRecalculationTimelineCalculationEvent(tranche.date, legislation = this, tranche),
      )
    }

    override fun commencementDate(): LocalDate = tranches.minOf { it.date }

    override fun isSentenceSubjectToTraches(sentence: CalculableSentence) = sentence is StandardDeterminateSentence && filter.isIncluded(sentence)

    /*
     * ADAs should always be included in the final release dates. We remove them when comparing to the standard release date as if they would be due for
     * release without them then they are not eligible for early release.
     * We also remove ADAs when deciding whether to default to the tranche commencement date for the same reason and in the case they are defaulted to tranche
     * commencement the ADAs are then added onto it.
     */
    override fun applyDefaulting(postLegislationDateAndAwarded: DateAndAwarded, preLegislationDateAndAwarded: DateAndAwarded?, earliestApplicableDate: LocalDate?): DefaultingResult = if (preLegislationDateAndAwarded != null && postLegislationDateAndAwarded.date.minusDays(postLegislationDateAndAwarded.awarded).isAfter(preLegislationDateAndAwarded.date.minusDays(preLegislationDateAndAwarded.awarded))) {
      // the post legislation date is after the pre-legislation date then it is likely due to a post-commencement sentence being imposed consecutively. in this case the post-legislation date should be retained without defaulting
      DefaultingResult(postLegislationDateAndAwarded.date, DefaultingOutcome.RETAINED_POST_LEGISLATION_DATE)
    } else if (preLegislationDateAndAwarded != null && earliestApplicableDate != null && earliestApplicableDate.isAfter(preLegislationDateAndAwarded.date.minusDays(preLegislationDateAndAwarded.awarded))) {
      // if the pre-legislation date is before the effective date it should be retained
      DefaultingResult(preLegislationDateAndAwarded.date, DefaultingOutcome.RETAINED_PRE_LEGISLATION_DATE)
    } else if (earliestApplicableDate != null && earliestApplicableDate.isAfter(postLegislationDateAndAwarded.date.minusDays(postLegislationDateAndAwarded.awarded))) {
      // if the post-legislation date is before the earliest applicable date then it should become the earliest applicable date plus any ADAs
      DefaultingResult(earliestApplicableDate.plusDays(postLegislationDateAndAwarded.awarded), DefaultingOutcome.DEFAULTED_TO_EARLIEST_APPLICABLE_DATE)
    } else {
      // we can use the post legislation date
      DefaultingResult(postLegislationDateAndAwarded.date, DefaultingOutcome.RETAINED_POST_LEGISLATION_DATE)
    }

    /*
     * Under progression model rules sentences of less than 12 months for offences committed before ORA are no longer
     * eligible for unconditional release and should have CRD + SLED instead of ARD + SED.
     */
    override fun modifyConditionalReleaseAndReleaseDateTypes(sentence: CalculableSentence) {
      if (sentence.durationIsLessThan(12, ChronoUnit.MONTHS) && sentence.offence.committedAt?.isBefore(ImportantDates.ORA_DATE) == true) {
        sentence.sentenceCalculation.isReleaseDateConditional = true
        val switchedArdAndSedForCrdAndSled = sentence.releaseDateTypes.initialTypes.toMutableList()
        switchedArdAndSedForCrdAndSled += ReleaseDateType.SLED
        switchedArdAndSedForCrdAndSled += ReleaseDateType.CRD
        switchedArdAndSedForCrdAndSled -= ReleaseDateType.SED
        switchedArdAndSedForCrdAndSled -= ReleaseDateType.ARD
        sentence.releaseDateTypes = sentence.releaseDateTypes.copy(initialTypes = switchedArdAndSedForCrdAndSled)
      }
    }
  }
}
