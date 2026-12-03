package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import jakarta.transaction.Transactional
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.event.PrisonerBookingMovedEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.event.PrisonerMergedEvent
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerModifiedReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ApprovedDatesSubmissionRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationRequestRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository

@Service
class PrisonerEventService(
  private val featureToggles: FeatureToggles,
  private val calculationRequestRepository: CalculationRequestRepository,
  private val approvedDatesSubmissionRepository: ApprovedDatesSubmissionRepository,
  private val legacySentenceCalculationRepository: LegacySentenceCalculationRepository,
  private val legacySentenceCalculationService: LegacySentenceCalculationService,
  private val eventService: EventService,
) {

  @Transactional
  fun handlePrisonerMerged(event: PrisonerMergedEvent) {
    if (featureToggles.moveAndMergeEventsEnabled) {
      LOGGER.info("Handling prisoner merge event from ${event.additionalInformation.removedNomsNumber} to ${event.additionalInformation.nomsNumber}.")
      calculationRequestRepository.mergePrisoners(fromPrisoner = event.additionalInformation.removedNomsNumber, toPrisoner = event.additionalInformation.nomsNumber, reason = PrisonerModifiedReason.PRISONER_MERGE)
      approvedDatesSubmissionRepository.mergePrisoners(fromPrisoner = event.additionalInformation.removedNomsNumber, toPrisoner = event.additionalInformation.nomsNumber, reason = PrisonerModifiedReason.PRISONER_MERGE)
      legacySentenceCalculationRepository.mergePrisoners(fromPrisoner = event.additionalInformation.removedNomsNumber, toPrisoner = event.additionalInformation.nomsNumber)
      eventService.publishReleaseDatesChangedEvent(event.additionalInformation.nomsNumber)
      eventService.publishReleaseDatesChangedEvent(event.additionalInformation.removedNomsNumber)
    } else {
      LOGGER.info("Ignoring prisoner merge event from ${event.additionalInformation.removedNomsNumber} to ${event.additionalInformation.nomsNumber} as the feature toggle is off.")
    }
  }

  @Transactional
  fun handleBookingMoved(event: PrisonerBookingMovedEvent) {
    if (featureToggles.moveAndMergeEventsEnabled) {
      LOGGER.info("Handling booking move event for booking ${event.additionalInformation.bookingId} from ${event.additionalInformation.movedFromNomsNumber} to ${event.additionalInformation.movedToNomsNumber}.")
      calculationRequestRepository.moveBooking(bookingId = event.additionalInformation.bookingId.toLong(), fromPrisoner = event.additionalInformation.movedFromNomsNumber, toPrisoner = event.additionalInformation.movedToNomsNumber, reason = PrisonerModifiedReason.BOOKING_MOVE)
      approvedDatesSubmissionRepository.moveBooking(bookingId = event.additionalInformation.bookingId.toLong(), fromPrisoner = event.additionalInformation.movedFromNomsNumber, toPrisoner = event.additionalInformation.movedToNomsNumber, reason = PrisonerModifiedReason.BOOKING_MOVE)
      legacySentenceCalculationRepository.moveBooking(bookingId = event.additionalInformation.bookingId.toLong(), fromPrisoner = event.additionalInformation.movedFromNomsNumber, toPrisoner = event.additionalInformation.movedToNomsNumber)
      eventService.publishReleaseDatesChangedEvent(event.additionalInformation.movedFromNomsNumber)
      eventService.publishReleaseDatesChangedEvent(event.additionalInformation.movedToNomsNumber)
      // we may have moved the latest calculation for the prisoner so ensure the new latest legacy sentence calc has a matching CRDS calc
      legacySentenceCalculationService.ensureLatestCalcIsInCrds(event.additionalInformation.movedFromNomsNumber)
    } else {
      LOGGER.info("Ignoring booking move event for booking ${event.additionalInformation.bookingId} from ${event.additionalInformation.movedFromNomsNumber} to ${event.additionalInformation.movedToNomsNumber} as the feature toggle is off.")
    }
  }

  companion object {
    private val LOGGER: Logger = LoggerFactory.getLogger(this::class.java)
  }
}
