package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import arrow.core.left
import arrow.core.right
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.WebClientResponseException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.exceptions.CrdWebException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDateValue
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesBulkResponse
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSourceType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.LatestBooking
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import java.time.LocalDate
import java.time.LocalDateTime

class PrisonerReleaseDatesServiceTest {
  private val prisonService = mock<PrisonService>()
  private val service = PrisonerReleaseDatesService(prisonService)
  private val prisonerNumber = "A1234BC"
  private val bookingId = 1234567L
  private val prisonerDetails = PrisonerDetails(
    bookingId = bookingId,
    offenderNo = prisonerNumber,
    dateOfBirth = LocalDate.of(1980, 1, 1),
  )

  @Test
  fun `returns individual dates for the latest booking`() {
    whenever(prisonService.getOffenderDetail(prisonerNumber)).thenReturn(prisonerDetails)
    whenever(prisonService.getOffenderKeyDates(bookingId)).thenReturn(
      keyDates(
        conditionalReleaseDate = LocalDate.of(2027, 6, 15),
        sentenceExpiryDate = LocalDate.of(2027, 12, 15),
      ).right(),
    )

    assertThat(service.getReleaseDates(prisonerNumber)).isEqualTo(
      PrisonerReleaseDates(
        prisonerNumber = prisonerNumber,
        source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, bookingId),
        dates = listOf(
          ReleaseDateValue(ReleaseDateType.SED, LocalDate.of(2027, 12, 15)),
          ReleaseDateValue(ReleaseDateType.CRD, LocalDate.of(2027, 6, 15)),
        ),
      ),
    )
  }

  @Test
  fun `returns an empty date list when the latest booking calculation has no dates`() {
    whenever(prisonService.getOffenderDetail(prisonerNumber)).thenReturn(prisonerDetails)
    whenever(prisonService.getOffenderKeyDates(bookingId)).thenReturn(keyDates().right())

    assertThat(service.getReleaseDates(prisonerNumber).dates).isEmpty()
  }

  @Test
  fun `returns not found when the prisoner does not exist`() {
    whenever(prisonService.getOffenderDetail(prisonerNumber)).thenThrow(WebClientResponseException(404, "Not found", null, null, null))

    val exception = assertThrows<CrdWebException> { service.getReleaseDates(prisonerNumber) }

    assertThat(exception.status).isEqualTo(HttpStatus.NOT_FOUND)
    verify(prisonService, never()).getOffenderKeyDates(bookingId)
  }

  @Test
  fun `returns an empty date list when the latest booking has no calculation`() {
    whenever(prisonService.getOffenderDetail(prisonerNumber)).thenReturn(prisonerDetails)
    whenever(prisonService.getOffenderKeyDates(bookingId)).thenReturn("Booking ($bookingId) not found or has no calculations".left())

    assertThat(service.getReleaseDates(prisonerNumber)).isEqualTo(
      PrisonerReleaseDates(
        prisonerNumber = prisonerNumber,
        source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, bookingId),
        dates = emptyList(),
      ),
    )
  }

  @Test
  fun `returns release dates for prisoners and notFound for prisoners that dont have a booking`() {
    whenever(prisonService.getLatestBookingIds(listOf(prisonerNumber, "B2345CD", "Z9999ZZ"))).thenReturn(
      listOf(LatestBooking(prisonerNumber, bookingId), LatestBooking("B2345CD", 7654321L)),
    )
    whenever(prisonService.getLatestOffenderKeyDates(listOf(bookingId, 7654321L))).thenReturn(
      mapOf(
        bookingId to keyDates(sentenceExpiryDate = LocalDate.of(2027, 12, 15)),
        7654321L to null,
      ),
    )

    assertThat(service.getReleaseDates(listOf(prisonerNumber, "B2345CD", "Z9999ZZ", prisonerNumber))).isEqualTo(
      ReleaseDatesBulkResponse(
        releaseDates = listOf(
          PrisonerReleaseDates(
            prisonerNumber = prisonerNumber,
            source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, bookingId),
            dates = listOf(ReleaseDateValue(ReleaseDateType.SED, LocalDate.of(2027, 12, 15))),
          ),
          PrisonerReleaseDates(
            prisonerNumber = "B2345CD",
            source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, 7654321L),
            dates = emptyList(),
          ),
        ),
        notFound = listOf("Z9999ZZ"),
      ),
    )
    verify(prisonService).getLatestBookingIds(listOf(prisonerNumber, "B2345CD", "Z9999ZZ"))
    verify(prisonService).getLatestOffenderKeyDates(listOf(bookingId, 7654321L))
    verify(prisonService, never()).getOffenderDetail(prisonerNumber)
  }

  @Test
  fun `rejects an empty list and a list over 1000`() {
    assertThrows<CrdWebException> { service.getReleaseDates(emptyList()) }.also {
      assertThat(it.status).isEqualTo(HttpStatus.BAD_REQUEST)
    }
    assertThrows<CrdWebException> { service.getReleaseDates(List(1001) { prisonerNumber }) }.also {
      assertThat(it.status).isEqualTo(HttpStatus.BAD_REQUEST)
    }
  }

  private fun keyDates(
    sentenceExpiryDate: LocalDate? = null,
    licenceExpiryDate: LocalDate? = null,
    conditionalReleaseDate: LocalDate? = null,
  ) = OffenderKeyDates(
    reasonCode = "NEW",
    calculatedAt = LocalDateTime.of(2026, 1, 2, 10, 30),
    calculatedByUserId = "username",
    sentenceExpiryDate = sentenceExpiryDate,
    licenceExpiryDate = licenceExpiryDate,
    conditionalReleaseDate = conditionalReleaseDate,
  )
}
