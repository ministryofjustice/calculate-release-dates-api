package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import arrow.core.getOrElse
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClientResponseException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.exceptions.CrdWebException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDateValue
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesBulkResponse
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSourceType

@Service
class PrisonerReleaseDatesService(
  private val prisonService: PrisonService,
) {
  // TODO Once the useCrdsAsSourceOfDates feature is fully enabled this functionality can be significantly simplified
  fun getReleaseDates(prisonerNumber: String): PrisonerReleaseDates {
    val bookingId = latestBookingId(prisonerNumber)
    val keyDates = prisonService.getOffenderKeyDates(bookingId).getOrElse { message ->
      // latestBookingId has already loaded this booking and ensured the booking exists, so this 404 message means it has no calculation.
      if (message == "Booking ($bookingId) not found or has no calculations") {
        return releaseDates(prisonerNumber, bookingId, emptyList())
      }
      throw CrdWebException(message, HttpStatus.INTERNAL_SERVER_ERROR)
    }
    return releaseDates(prisonerNumber, bookingId, individualDates(keyDates))
  }

  fun getReleaseDates(prisonerNumbers: List<String>): ReleaseDatesBulkResponse {
    if (prisonerNumbers.isEmpty() || prisonerNumbers.size > MAX_PRISONER_NUMBERS) {
      throw CrdWebException("Between 1 and $MAX_PRISONER_NUMBERS prisoner numbers must be supplied.", HttpStatus.BAD_REQUEST)
    }

    val distinctPrisonerNumbers = prisonerNumbers.distinct()
    val bookingsByPrisonerNumber = prisonService.getLatestBookingIds(distinctPrisonerNumbers).associateBy { it.offenderNo }
    val foundBookings = distinctPrisonerNumbers.mapNotNull { prisonerNumber ->
      bookingsByPrisonerNumber[prisonerNumber]?.bookingId?.let { bookingId -> prisonerNumber to bookingId }
    }
    val notFound = distinctPrisonerNumbers.filter { bookingsByPrisonerNumber[it] == null }
    val keyDatesByBookingId = if (foundBookings.isEmpty()) {
      emptyMap()
    } else {
      prisonService.getLatestOffenderKeyDates(foundBookings.map { it.second })
    }
    val releaseDates = foundBookings.map { (prisonerNumber, bookingId) ->
      releaseDates(prisonerNumber, bookingId, keyDatesByBookingId[bookingId]?.let { individualDates(it) }.orEmpty())
    }
    return ReleaseDatesBulkResponse(releaseDates, notFound)
  }

  private fun latestBookingId(prisonerNumber: String): Long = try {
    prisonService.getOffenderDetail(prisonerNumber).bookingId ?: throw CrdWebException("No booking id for $prisonerNumber", HttpStatus.NOT_FOUND)
  } catch (exception: WebClientResponseException) {
    if (HttpStatus.NOT_FOUND.isSameCodeAs(exception.statusCode)) {
      throw CrdWebException("Prisoner ($prisonerNumber) could not be found", HttpStatus.NOT_FOUND)
    }
    throw CrdWebException(exception.message, HttpStatus.INTERNAL_SERVER_ERROR)
  }

  private fun releaseDates(prisonerNumber: String, bookingId: Long, dates: List<ReleaseDateValue>) = PrisonerReleaseDates(
    prisonerNumber = prisonerNumber,
    source = ReleaseDatesSource(type = ReleaseDatesSourceType.BOOKING, bookingId = bookingId),
    dates = dates,
  )

  private fun individualDates(keyDates: OffenderKeyDates): List<ReleaseDateValue> = listOfNotNull(
    keyDates.sentenceExpiryDate?.let { ReleaseDateValue(ReleaseDateType.SED, it) },
    keyDates.licenceExpiryDate?.let { ReleaseDateValue(ReleaseDateType.LED, it) },
    keyDates.conditionalReleaseDate?.let { ReleaseDateValue(ReleaseDateType.CRD, it) },
    keyDates.automaticReleaseDate?.let { ReleaseDateValue(ReleaseDateType.ARD, it) },
    keyDates.homeDetentionCurfewEligibilityDate?.let { ReleaseDateValue(ReleaseDateType.HDCED, it) },
    keyDates.topupSupervisionExpiryDate?.let { ReleaseDateValue(ReleaseDateType.TUSED, it) },
    keyDates.postRecallReleaseDate?.let { ReleaseDateValue(ReleaseDateType.PRRD, it) },
    keyDates.paroleEligibilityDate?.let { ReleaseDateValue(ReleaseDateType.PED, it) },
    keyDates.releaseOnTemporaryLicenceDate?.let { ReleaseDateValue(ReleaseDateType.ROTL, it) },
    keyDates.earlyRemovalSchemeEligibilityDate?.let { ReleaseDateValue(ReleaseDateType.ERSED, it) },
    keyDates.homeDetentionCurfewApprovedDate?.let { ReleaseDateValue(ReleaseDateType.HDCAD, it) },
    keyDates.midTermDate?.let { ReleaseDateValue(ReleaseDateType.MTD, it) },
    keyDates.earlyTermDate?.let { ReleaseDateValue(ReleaseDateType.ETD, it) },
    keyDates.lateTermDate?.let { ReleaseDateValue(ReleaseDateType.LTD, it) },
    keyDates.approvedParoleDate?.let { ReleaseDateValue(ReleaseDateType.APD, it) },
    keyDates.nonParoleDate?.let { ReleaseDateValue(ReleaseDateType.NPD, it) },
    keyDates.dtoPostRecallReleaseDate?.let { ReleaseDateValue(ReleaseDateType.DPRRD, it) },
    keyDates.tariffDate?.let { ReleaseDateValue(ReleaseDateType.Tariff, it) },
    keyDates.tariffExpiredRemovalSchemeEligibilityDate?.let { ReleaseDateValue(ReleaseDateType.TERSED, it) },
  )

  private companion object {
    const val MAX_PRISONER_NUMBERS = 1000
  }
}
