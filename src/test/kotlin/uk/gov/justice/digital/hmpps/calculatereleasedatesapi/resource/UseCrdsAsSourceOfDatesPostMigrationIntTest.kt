package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.test.context.jdbc.Sql
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aFullyCompletedLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aMinimalLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.IntegrationTestBase
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.MockPrisonService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.PrisonApiExtension.Companion.prisonApi
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Agency
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.HistoricCalculationSummaryPage
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.LatestCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NomisCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OperativeSentenceEnvelope
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OperativeSentenceEnvelopeSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationMigrationRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationToCrdsMappingResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ApprovedDatesSubmissionRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationOutcomeRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationRequestRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import java.time.LocalDate
import java.time.LocalDateTime

@Sql(scripts = ["classpath:/test_data/reset-base-data.sql", "classpath:/test_data/load-base-data.sql"])
@SpringBootTest(webEnvironment = RANDOM_PORT, properties = ["feature-toggles.use-crds-as-source-of-dates=true"])
class UseCrdsAsSourceOfDatesPostMigrationIntTest(private val mockPrisonService: MockPrisonService) : IntegrationTestBase() {
  @Autowired
  lateinit var legacySentenceCalculationRepository: LegacySentenceCalculationRepository

  @Autowired
  lateinit var calculationRequestRepository: CalculationRequestRepository

  @Autowired
  lateinit var calculationOutcomeRepository: CalculationOutcomeRepository

  @Autowired
  lateinit var approvedDatesSubmissionRepository: ApprovedDatesSubmissionRepository

  private val jsonTransformation = JsonTransformation()

  @BeforeEach
  fun setUp() {
    mockPrisonService.stubPostOffenderDates(BOOKING_ID)
    mockPrisonService.withInstAgencies(
      listOf(Agency("ABC", "prison ABC")),
    )
    mockPrisonService.withNomisCalculationReasons(
      listOf(NomisCalculationReason("NEW", "New Sentence")),
    )
    mockPrisonService.stubPrisoner(PrisonerDetails(BOOKING_ID, PRISONER_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
    prisonApi.stubGetSentencesAndOffences(BOOKING_ID, jsonTransformation.getAllSentenceAndOffencesJson("1")[PRISONER_ID]!!)
  }

  @Test
  fun `Can use all latest calc and historical APIs post-migration if the latest calc was a CRDS calc`() {
    val prelim = createPreliminaryCalculation(PRISONER_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId)

    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, bookingId = BOOKING_ID, calculationDate = LocalDateTime.of(2020, 1, 1, 10, 45))
    val aCrdsCalc = aFullyCompletedLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, bookingId = BOOKING_ID, commentText = "CRDS: ${confirmed.calculationReference}", calculationDate = LocalDateTime.of(2020, 1, 2, 15, 30))
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc, aCrdsCalc))

    val response = migrateAPrisoner(request, PRISONER_ID)

    assertThat(response.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(aNomisCalc.nomisCalculationId, null),
      LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId),
    )

    val latestCalculation = webTestClient.get()
      .uri("/calculation/${PRISONER_ID}/latest")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<LatestCalculation>()
      .returnResult().responseBody!!
    assertThat(latestCalculation.dates).isNotNull
    assertThat(latestCalculation.source).isEqualTo(CalculationSource.CRDS)

    val overview = getPrisonerOverview(PRISONER_ID)
    assertThat(overview.latestCalculation?.source).isEqualTo(CalculationSource.CRDS)
    assertThat(overview.recentCalculations).hasSize(2)
    assertThat(overview.recentCalculations[0].calculationSource).isEqualTo(CalculationSource.CRDS)
    assertThat(overview.recentCalculations[1].calculationSource).isEqualTo(CalculationSource.NOMIS)

    val calculationHistory = webTestClient.get()
      .uri("/calculation-history/${PRISONER_ID}?page=1&size=10")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<HistoricCalculationSummaryPage>()
      .returnResult().responseBody!!

    assertThat(calculationHistory.page.totalItems).isEqualTo(2)
    assertThat(calculationHistory.items).hasSize(2)
    assertThat(calculationHistory.items[0].calculationSource).isEqualTo(CalculationSource.CRDS)
    assertThat(calculationHistory.items[1].calculationSource).isEqualTo(CalculationSource.NOMIS)

    val operativeSentenceEnvelope = webTestClient.get()
      .uri("/operative-sentence-envelope/${PRISONER_ID}")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("CALCULATE_RELEASE_DATES__SENTENCE_ENVELOPE__RO")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<OperativeSentenceEnvelope>()
      .returnResult().responseBody!!
    assertThat(operativeSentenceEnvelope.sentenceEnvelopeSource).isEqualTo(OperativeSentenceEnvelopeSource.CRDS)
  }

  @Test
  fun `Can use all latest calc and historical APIs post-migration if the latest calc was a NOMIS calc`() {
    val prelim = createPreliminaryCalculation(PRISONER_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId)

    val aNomisCalc = aFullyCompletedLegacySentenceCalculationDto().copy(
      nomisCalculationId = 745,
      prisonerId = PRISONER_ID,
      bookingId = BOOKING_ID,
      commentText = "Not CRDS.",
      calculationDate = LocalDateTime.of(2020, 1, 3, 10, 45),
      calculationReasonCode = "CORRECTN",
    )
    val aCrdsCalc = aFullyCompletedLegacySentenceCalculationDto().copy(
      nomisCalculationId = 845,
      prisonerId = PRISONER_ID,
      bookingId = BOOKING_ID,
      commentText = "CRDS: ${confirmed.calculationReference}",
      calculationDate = LocalDateTime.of(2020, 1, 2, 15, 30),
    )
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc, aCrdsCalc))

    val response = migrateAPrisoner(request, PRISONER_ID)

    val nomisCalcMappingResult = response.mappingResults.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }
    assertThat(nomisCalcMappingResult!!.crdsCalculationId).isNotNull
    assertThat(response.mappingResults.find { it.nomisCalculationId == aCrdsCalc.nomisCalculationId }).isEqualTo(LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId))

    val latestCalculation = webTestClient.get()
      .uri("/calculation/${PRISONER_ID}/latest")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<LatestCalculation>()
      .returnResult().responseBody!!
    assertThat(latestCalculation.dates).isNotNull
    assertThat(latestCalculation.source).isEqualTo(CalculationSource.NOMIS)

    val overview = getPrisonerOverview(PRISONER_ID)
    assertThat(overview.latestCalculation?.source).isEqualTo(CalculationSource.NOMIS)
    assertThat(overview.recentCalculations).hasSize(2)
    assertThat(overview.recentCalculations[0].calculationSource).isEqualTo(CalculationSource.NOMIS)
    assertThat(overview.recentCalculations[1].calculationSource).isEqualTo(CalculationSource.CRDS)

    val calculationHistory = webTestClient.get()
      .uri("/calculation-history/${PRISONER_ID}?page=1&size=10")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<HistoricCalculationSummaryPage>()
      .returnResult().responseBody!!

    assertThat(calculationHistory.page.totalItems).isEqualTo(2)
    assertThat(calculationHistory.items).hasSize(2)
    assertThat(calculationHistory.items[0].calculationSource).isEqualTo(CalculationSource.NOMIS)
    assertThat(calculationHistory.items[1].calculationSource).isEqualTo(CalculationSource.CRDS)

    val operativeSentenceEnvelope = webTestClient.get()
      .uri("/operative-sentence-envelope/${PRISONER_ID}")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("CALCULATE_RELEASE_DATES__SENTENCE_ENVELOPE__RO")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<OperativeSentenceEnvelope>()
      .returnResult().responseBody!!
    assertThat(operativeSentenceEnvelope.sentenceEnvelopeSource).isEqualTo(OperativeSentenceEnvelopeSource.NOMIS)
  }

  companion object {
    private const val PRISONER_ID = "default"
    private val BOOKING_ID = PRISONER_ID.hashCode().toLong()
  }
}
