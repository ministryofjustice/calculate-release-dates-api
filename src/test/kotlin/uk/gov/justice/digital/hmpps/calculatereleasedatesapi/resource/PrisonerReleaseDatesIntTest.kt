package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.IntegrationTestBase
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.MockPrisonService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDateValue
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesBulkResponse
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSourceType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.LatestBooking
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import java.time.LocalDate
import java.time.LocalDateTime

class PrisonerReleaseDatesIntTest(private val mockPrisonService: MockPrisonService) : IntegrationTestBase() {

  @Test
  fun `returns latest release dates for a prisoner`() {
    mockPrisonService.stubPrisoner(prisonerDetails)
    mockPrisonService.stubKeyDates(
      BOOKING_ID,
      OffenderKeyDates(
        reasonCode = "NEW",
        calculatedAt = LocalDateTime.of(2026, 1, 2, 10, 30),
        calculatedByUserId = "username",
        conditionalReleaseDate = LocalDate.of(2027, 6, 15),
        sentenceExpiryDate = LocalDate.of(2027, 12, 15),
      ),
    )

    val releaseDates = webTestClient.get()
      .uri("/person/$PRISONER_NUMBER/release-dates")
      .accept(MediaType.APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("CALCULATE_RELEASE_DATES__RELEASE_DATES__RO")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(MediaType.APPLICATION_JSON)
      .expectBody<PrisonerReleaseDates>()
      .returnResult().responseBody!!

    assertThat(releaseDates).isEqualTo(
      PrisonerReleaseDates(
        prisonerNumber = PRISONER_NUMBER,
        source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, BOOKING_ID),
        dates = listOf(
          ReleaseDateValue(ReleaseDateType.SED, LocalDate.of(2027, 12, 15)),
          ReleaseDateValue(ReleaseDateType.CRD, LocalDate.of(2027, 6, 15)),
        ),
      ),
    )
  }

  @Test
  fun `returns an empty date list when the latest booking has no calculation`() {
    mockPrisonService.stubPrisoner(prisonerWithNoCalculation)
    mockPrisonService.stubKeyDatesNotFound(NO_CALCULATION_BOOKING_ID)

    val releaseDates = webTestClient.get()
      .uri("/person/$PRISONER_WITH_NO_CALCULATION/release-dates")
      .accept(MediaType.APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("CALCULATE_RELEASE_DATES__RELEASE_DATES__RO")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(MediaType.APPLICATION_JSON)
      .expectBody<PrisonerReleaseDates>()
      .returnResult().responseBody!!

    assertThat(releaseDates).isEqualTo(
      PrisonerReleaseDates(
        prisonerNumber = PRISONER_WITH_NO_CALCULATION,
        source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, NO_CALCULATION_BOOKING_ID),
        dates = emptyList(),
      ),
    )
  }

  @Test
  fun `returns release dates for passed in prisoners and omits prisoners with no booking`() {
    mockPrisonService.stubLatestBookingIds(
      listOf(
        LatestBooking(PRISONER_NUMBER, BOOKING_ID),
        LatestBooking(PRISONER_WITH_NO_CALCULATION, NO_CALCULATION_BOOKING_ID),
      ),
    )
    mockPrisonService.stubKeyDates(
      BOOKING_ID,
      OffenderKeyDates(
        reasonCode = "NEW",
        calculatedAt = LocalDateTime.of(2026, 1, 2, 10, 30),
        calculatedByUserId = "username",
        conditionalReleaseDate = LocalDate.of(2027, 6, 15),
        sentenceExpiryDate = LocalDate.of(2027, 12, 15),
      ),
    )
    mockPrisonService.stubKeyDatesNotFound(NO_CALCULATION_BOOKING_ID)

    val response = webTestClient.post()
      .uri("/person/release-dates")
      .contentType(MediaType.APPLICATION_JSON)
      .accept(MediaType.APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("CALCULATE_RELEASE_DATES__RELEASE_DATES__RO")))
      .bodyValue(ReleaseDatesRequest(listOf(PRISONER_NUMBER, PRISONER_WITH_NO_CALCULATION, "Z9999ZZ")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(MediaType.APPLICATION_JSON)
      .expectBody<ReleaseDatesBulkResponse>()
      .returnResult().responseBody!!

    assertThat(response).isEqualTo(
      ReleaseDatesBulkResponse(
        releaseDates = listOf(
          PrisonerReleaseDates(
            prisonerNumber = PRISONER_NUMBER,
            source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, BOOKING_ID),
            dates = listOf(
              ReleaseDateValue(ReleaseDateType.SED, LocalDate.of(2027, 12, 15)),
              ReleaseDateValue(ReleaseDateType.CRD, LocalDate.of(2027, 6, 15)),
            ),
          ),
          PrisonerReleaseDates(
            prisonerNumber = PRISONER_WITH_NO_CALCULATION,
            source = ReleaseDatesSource(ReleaseDatesSourceType.BOOKING, NO_CALCULATION_BOOKING_ID),
            dates = emptyList(),
          ),
        ),
        notFound = listOf("Z9999ZZ"),
      ),
    )
  }

  companion object {
    private const val PRISONER_NUMBER = "A1234BC"
    private const val BOOKING_ID = 1234567L
    private const val PRISONER_WITH_NO_CALCULATION = "B2345CD"
    private const val NO_CALCULATION_BOOKING_ID = 7654321L
    private val prisonerDetails = PrisonerDetails(
      bookingId = BOOKING_ID,
      offenderNo = PRISONER_NUMBER,
      dateOfBirth = LocalDate.of(1980, 1, 1),
    )
    private val prisonerWithNoCalculation = PrisonerDetails(
      bookingId = NO_CALCULATION_BOOKING_ID,
      offenderNo = PRISONER_WITH_NO_CALCULATION,
      dateOfBirth = LocalDate.of(1980, 1, 1),
    )
  }
}
