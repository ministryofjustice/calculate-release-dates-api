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
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSourceType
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

  companion object {
    private const val PRISONER_NUMBER = "A1234BC"
    private const val BOOKING_ID = 1234567L
    private val prisonerDetails = PrisonerDetails(
      bookingId = BOOKING_ID,
      offenderNo = PRISONER_NUMBER,
      dateOfBirth = LocalDate.of(1980, 1, 1),
    )
  }
}
