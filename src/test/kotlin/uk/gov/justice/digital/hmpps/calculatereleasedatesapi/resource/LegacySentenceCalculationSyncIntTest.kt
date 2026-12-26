package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.test.context.jdbc.Sql
import org.springframework.test.web.reactive.server.expectBody
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aMinimalLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CalculationStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.IntegrationTestBase
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.MockPrisonService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ManuallyEnteredDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NomisCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SubmittedDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationToCrdsMappingResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ApprovedDatesSubmissionRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationRequestRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import java.time.LocalDateTime
import kotlin.jvm.optionals.getOrNull

@Sql(scripts = ["classpath:/test_data/reset-base-data.sql", "classpath:/test_data/load-base-data.sql"])
class LegacySentenceCalculationSyncIntTest(private val mockPrisonService: MockPrisonService) : IntegrationTestBase() {
  @Autowired
  lateinit var legacySentenceCalculationRepository: LegacySentenceCalculationRepository

  @Autowired
  lateinit var calculationRequestRepository: CalculationRequestRepository

  @Autowired
  lateinit var approvedDatesSubmissionRepository: ApprovedDatesSubmissionRepository

  @BeforeEach
  fun setUp() {
    mockPrisonService.stubPostOffenderDates(PRISONER_ID.hashCode().toLong())
    mockPrisonService.withNomisCalculationReasons(
      listOf(NomisCalculationReason("NEW", "New Sentence")),
    )
  }

  @Test
  fun `Can create a NOMIS only calc via sync and create a new CRDS calc if it's the latest`() {
    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, nomisCalculationId = 59, calculationDate = LocalDateTime.now().minusDays(1))

    val response = syncANewLegacyCalc(aNomisCalc)

    assertThat(response.nomisCalculationId).isEqualTo(aNomisCalc.nomisCalculationId)
    assertThat(response.crdsCalculationId).isNotNull
    assertThat(legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)).hasSize(1)
    val firstCreatedRequest = calculationRequestRepository.findById(response.crdsCalculationId!!).getOrNull()
    assertThat(firstCreatedRequest?.calculationType).isEqualTo(CalculationType.ENTERED_IN_NOMIS)
    assertThat(firstCreatedRequest?.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val anotherNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, nomisCalculationId = 100, calculationDate = LocalDateTime.now())

    val theSecondResponse = syncANewLegacyCalc(anotherNomisCalc)

    assertThat(theSecondResponse.nomisCalculationId).isEqualTo(anotherNomisCalc.nomisCalculationId)
    assertThat(theSecondResponse.crdsCalculationId).isNotNull
    val secondCreatedRequest = calculationRequestRepository.findById(theSecondResponse.crdsCalculationId!!).getOrNull()
    assertThat(secondCreatedRequest?.calculationType).isEqualTo(CalculationType.ENTERED_IN_NOMIS)
    assertThat(secondCreatedRequest?.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)
    assertThat(legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)).hasSize(2)

    val firstCreatedRequestAfterSecondRequest = calculationRequestRepository.findById(response.crdsCalculationId).getOrNull()
    assertThat(firstCreatedRequestAfterSecondRequest?.calculationType).isEqualTo(CalculationType.ENTERED_IN_NOMIS)
    assertThat(firstCreatedRequestAfterSecondRequest?.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name) // still confirmed as linked to a different nomis calc
  }

  @Test
  fun `Can create a CRDS calc via sync`() {
    val prelim = createPreliminaryCalculation(PRISONER_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId, listOf(ManuallyEnteredDate(ReleaseDateType.ROTL, SubmittedDate(21, 6, 2027))))
    val aCrdsCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, commentText = "CRDS comment: ${confirmed.calculationReference}")

    val response = syncANewLegacyCalc(aCrdsCalc)

    assertThat(response).isEqualTo(LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId))

    val legacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)
    assertThat(legacySentenceCalculation).hasSize(1)
    assertThat(legacySentenceCalculation.first().calculationRequestId).isEqualTo(confirmed.calculationRequestId)
    assertThat(legacySentenceCalculation.first().crdsCalculationReference).isEqualTo(confirmed.calculationReference)
  }

  @Test
  fun `Can update a NOMIS only calc via sync`() {
    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, commentText = "Original comment")

    val createResponse = syncANewLegacyCalc(aNomisCalc)
    assertThat(createResponse.nomisCalculationId).isEqualTo(aNomisCalc.nomisCalculationId)
    val firstCreatedRequest = calculationRequestRepository.findById(createResponse.crdsCalculationId!!).getOrNull()
    assertThat(firstCreatedRequest?.calculationType).isEqualTo(CalculationType.ENTERED_IN_NOMIS)
    assertThat(firstCreatedRequest?.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val updatedResponse = syncAnUpdatedLegacyCalc(aNomisCalc.copy(commentText = "Updated comment"))
    assertThat(updatedResponse.nomisCalculationId).isEqualTo(aNomisCalc.nomisCalculationId)
    val createdRequestFromUpdate = calculationRequestRepository.findById(updatedResponse.crdsCalculationId!!).getOrNull()
    assertThat(createdRequestFromUpdate?.calculationType).isEqualTo(CalculationType.ENTERED_IN_NOMIS)
    assertThat(createdRequestFromUpdate?.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val legacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)
    assertThat(legacySentenceCalculation).hasSize(1)
    assertThat(legacySentenceCalculation.first().commentText).isEqualTo("Updated comment")

    // should have created a new calculation_request on update and marked the old one as orphaned
    val originalCreatedRequestAfterUpdate = calculationRequestRepository.findByIdOrNull(createResponse.crdsCalculationId)
    assertThat(originalCreatedRequestAfterUpdate!!.calculationStatus).isEqualTo(CalculationStatus.ORPHANED.name)
  }

  @Test
  fun `Can update a CRDS calc via sync`() {
    val prelim = createPreliminaryCalculation(PRISONER_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId, listOf(ManuallyEnteredDate(ReleaseDateType.ROTL, SubmittedDate(21, 6, 2027))))
    val aCrdsCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, commentText = "CRDS comment: ${confirmed.calculationReference}")

    val response = syncANewLegacyCalc(aCrdsCalc)
    assertThat(response).isEqualTo(LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId))

    val secondPrelim = createPreliminaryCalculation(PRISONER_ID)
    val secondConfirmed = createConfirmCalculationForPrisoner(secondPrelim.calculationRequestId, listOf(ManuallyEnteredDate(ReleaseDateType.ROTL, SubmittedDate(21, 6, 2027))))
    val updatedResponse = syncAnUpdatedLegacyCalc(aCrdsCalc.copy(commentText = "CRDS comment: ${secondConfirmed.calculationReference}"))
    assertThat(updatedResponse).isEqualTo(LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, secondConfirmed.calculationRequestId))

    val legacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)
    assertThat(legacySentenceCalculation).hasSize(1)
    assertThat(legacySentenceCalculation.first().calculationRequestId).isEqualTo(secondConfirmed.calculationRequestId)
    assertThat(legacySentenceCalculation.first().crdsCalculationReference).isEqualTo(secondConfirmed.calculationReference)
  }

  @Test
  fun `Can delete a NOMIS only calc via sync`() {
    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID)

    val createResponse = syncANewLegacyCalc(aNomisCalc)
    assertThat(createResponse.nomisCalculationId).isEqualTo(aNomisCalc.nomisCalculationId)

    syncADeletedLegacyCalc(aNomisCalc.nomisCalculationId)

    val legacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)
    assertThat(legacySentenceCalculation).isEmpty()

    // should have created a new calculation_request on create but marked as orphaned once deleted
    val originalCreatedRequestAfterUpdate = calculationRequestRepository.findByIdOrNull(createResponse.crdsCalculationId!!)
    assertThat(originalCreatedRequestAfterUpdate!!.calculationStatus).isEqualTo(CalculationStatus.ORPHANED.name)
  }

  @Test
  fun `Can delete a CRDS calc via sync`() {
    val prelim = createPreliminaryCalculation(PRISONER_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId, listOf(ManuallyEnteredDate(ReleaseDateType.ROTL, SubmittedDate(21, 6, 2027))))
    val aCrdsCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ID, commentText = "CRDS comment: ${confirmed.calculationReference}")

    val response = syncANewLegacyCalc(aCrdsCalc)
    assertThat(response).isEqualTo(LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId))

    syncADeletedLegacyCalc(aCrdsCalc.nomisCalculationId)

    val legacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ID)
    assertThat(legacySentenceCalculation).isEmpty()
  }

  private fun syncANewLegacyCalc(request: LegacySentenceCalculationDto) = webTestClient.post()
    .uri("/legacy-sentence-calculation/sync")
    .accept(APPLICATION_JSON)
    .contentType(APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__LEGACY_SENTENCE_CALCULATION__RW")))
    .bodyValue(request)
    .exchange()
    .expectStatus().isOk
    .expectBody<LegacySentenceCalculationToCrdsMappingResult>()
    .returnResult().responseBody!!

  private fun syncAnUpdatedLegacyCalc(request: LegacySentenceCalculationDto) = webTestClient.put()
    .uri("/legacy-sentence-calculation/sync")
    .accept(APPLICATION_JSON)
    .contentType(APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__LEGACY_SENTENCE_CALCULATION__RW")))
    .bodyValue(request)
    .exchange()
    .expectStatus().isOk
    .expectBody<LegacySentenceCalculationToCrdsMappingResult>()
    .returnResult().responseBody!!

  private fun syncADeletedLegacyCalc(id: Long) {
    webTestClient.delete()
      .uri("/legacy-sentence-calculation/sync/$id")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__LEGACY_SENTENCE_CALCULATION__RW")))
      .exchange()
      .expectStatus().isNoContent
      .returnResult()
  }

  companion object {
    private const val PRISONER_ID = "default"
  }
}
