package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.test.context.jdbc.Sql
import org.springframework.test.web.reactive.server.expectBody
import org.springframework.test.web.reactive.server.expectBodyList
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aFullyCompletedLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aMinimalLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CalculationStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.IntegrationTestBase
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.AdjustmentsApiExtension.Companion.adjustmentsApi
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.MockPrisonService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.PrisonApiExtension.Companion.DEFAULT
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.PrisonApiExtension.Companion.prisonApi
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.DetailedCalculationResults
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.LatestCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ManuallyEnteredDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NomisCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceCalculationSummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SubmittedDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationMigrationRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationToCrdsMappingResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ApprovedDatesSubmissionRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationOutcomeRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationRequestRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import java.time.LocalDate
import java.time.LocalDateTime

@Sql(scripts = ["classpath:/test_data/reset-base-data.sql", "classpath:/test_data/load-base-data.sql"])
class LegacySentenceCalculationMigrationIntTest(private val mockPrisonService: MockPrisonService) : IntegrationTestBase() {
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
    mockPrisonService.withNomisCalculationReasons(
      listOf(NomisCalculationReason("NEW", "New Sentence")),
    )
    val sentences = jsonTransformation.getAllSentenceAndOffencesJson("1")
    val movements = jsonTransformation.getAllExternalMovementsJson()

    listOf(PRISONER_ONE_OLD_BOOKING_ID, PRISONER_TWO_OLD_BOOKING_ID, BOOKING_ID_TO_MOVE).forEach {
      prisonApi.stubGetSentencesAndOffences(it, sentences[DEFAULT]!!)
      mockPrisonService.stubPostOffenderDates(it)
    }
    listOf(PRISONER_ONE_ID, PRISONER_TWO_ID).forEach {
      adjustmentsApi.stubGetAdjustments(it, "[]")
      prisonApi.stubExternalMovements(it, movements[DEFAULT]!!)
    }
    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = PRISONER_ONE_OLD_BOOKING_ID, offenderNo = PRISONER_ONE_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = PRISONER_TWO_OLD_BOOKING_ID, offenderNo = PRISONER_TWO_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
  }

  @Test
  fun `Can migrate legacy calculations for a prisoner with some matching CRDS calcs and some not but CRDS is the latest`() {
    val prelim = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId)

    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ONE_ID, calculationDate = LocalDateTime.of(2020, 1, 1, 10, 45))
    val aCrdsCalc = aFullyCompletedLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ONE_ID, commentText = "CRDS: ${confirmed.calculationReference}", calculationDate = LocalDateTime.of(2020, 1, 2, 15, 30))
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc, aCrdsCalc))

    val response = migrateAPrisoner(request, PRISONER_ONE_ID)

    assertThat(response.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(aNomisCalc.nomisCalculationId, null),
      LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId),
    )

    val legacySentenceCalculationsFromDb = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ONE_ID)
    assertThat(legacySentenceCalculationsFromDb).hasSize(2)
    assertThat(legacySentenceCalculationsFromDb.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }).isNotNull
    assertThat(legacySentenceCalculationsFromDb.find { it.nomisCalculationId == aCrdsCalc.nomisCalculationId }).isNotNull

    val legacySentenceCalculationFromReconciliationEndpoint = getAllByPrisonerId(PRISONER_ONE_ID)
    assertThat(legacySentenceCalculationFromReconciliationEndpoint).hasSize(2)
    assertThat(legacySentenceCalculationFromReconciliationEndpoint.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }).isNotNull
    assertThat(legacySentenceCalculationFromReconciliationEndpoint.find { it.nomisCalculationId == aCrdsCalc.nomisCalculationId }).isNotNull
  }

  @Test
  fun `Can migrate legacy calculations for a prisoner with some matching CRDS calcs and some not but NOMIS is the latest so a calculation request is created`() {
    val prelim = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId)

    val bookingId = PRISONER_ONE_ID.hashCode().toLong()

    val aNomisCalc = aFullyCompletedLegacySentenceCalculationDto().copy(
      nomisCalculationId = 745,
      prisonerId = PRISONER_ONE_ID,
      bookingId = bookingId,
      commentText = "Not CRDS.",
      calculationDate = LocalDateTime.of(2020, 1, 3, 10, 45),
      calculationReasonCode = "CORRECTN",
    )
    val aCrdsCalc = aFullyCompletedLegacySentenceCalculationDto().copy(
      nomisCalculationId = 845,
      prisonerId = PRISONER_ONE_ID,
      bookingId = bookingId,
      commentText = "CRDS: ${confirmed.calculationReference}",
      calculationDate = LocalDateTime.of(2020, 1, 2, 15, 30),
    )
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc, aCrdsCalc))

    val response = migrateAPrisoner(request, PRISONER_ONE_ID)

    val nomisCalcMappingResult = response.mappingResults.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }
    assertThat(nomisCalcMappingResult!!.crdsCalculationId).isNotNull
    assertThat(response.mappingResults.find { it.nomisCalculationId == aCrdsCalc.nomisCalculationId }).isEqualTo(LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId))

    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = bookingId, offenderNo = PRISONER_TWO_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
    prisonApi.stubGetSentencesAndOffences(bookingId, jsonTransformation.getAllSentenceAndOffencesJson("1")[PRISONER_ONE_ID]!!)
    stubKeyDates(aCrdsCalc)

    val detailedReleaseDatesResponse = webTestClient.get()
      .uri("/calculation/detailed-results/${nomisCalcMappingResult.crdsCalculationId}")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<DetailedCalculationResults>()
      .returnResult().responseBody!!

    assertThat(detailedReleaseDatesResponse.dates).isNotEmpty

    val latestCalculation = webTestClient.get()
      .uri("/calculation/${PRISONER_ONE_ID}/latest")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(APPLICATION_JSON)
      .expectBody<LatestCalculation>()
      .returnResult().responseBody!!
    assertThat(latestCalculation.dates).isNotNull

    val overview = getPrisonerOverview(PRISONER_ONE_ID)
    assertThat(overview.latestCalculation?.dates).isNotEmpty

    val newCalculationRequest = calculationRequestRepository.findById(nomisCalcMappingResult.crdsCalculationId!!).get()
    assertThat(newCalculationRequest.reasonForCalculation?.displayName).isEqualTo("Correcting an earlier sentence")
    assertThat(newCalculationRequest.otherReasonForCalculation).isNull()
    assertThat(newCalculationRequest.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val calculationOutcomes = calculationOutcomeRepository.findByCalculationRequestId(nomisCalcMappingResult.crdsCalculationId)
    assertThat(calculationOutcomes).hasSize(19)

    val prelimCalcRequest = calculationRequestRepository.findById(prelim.calculationRequestId).get()
    assertThat(prelimCalcRequest.calculationStatus).isEqualTo(CalculationStatus.PRELIMINARY.name)

    val confirmedCalcRequest = calculationRequestRepository.findById(confirmed.calculationRequestId).get()
    assertThat(confirmedCalcRequest.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)
  }

  @Test
  fun `Creating a CRDS calc with no dates add None as a date type`() {
    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(
      prisonerId = PRISONER_ONE_ID,
      bookingId = PRISONER_ONE_OLD_BOOKING_ID,
      calculationDate = LocalDateTime.of(2020, 1, 3, 10, 45),
    )
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc))

    val response = migrateAPrisoner(request, PRISONER_ONE_ID)

    val nomisCalcMappingResult = response.mappingResults.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }
    assertThat(nomisCalcMappingResult!!.crdsCalculationId).isNotNull

    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = PRISONER_ONE_OLD_BOOKING_ID, offenderNo = PRISONER_TWO_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
    prisonApi.stubGetSentencesAndOffences(PRISONER_ONE_OLD_BOOKING_ID, jsonTransformation.getAllSentenceAndOffencesJson("1")[PRISONER_ONE_ID]!!)
    stubKeyDates(aNomisCalc)

    webTestClient.get()
      .uri("/calculation/detailed-results/${nomisCalcMappingResult.crdsCalculationId}")
      .accept(APPLICATION_JSON)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
      .exchange()
      .expectStatus().isOk

    val calculationOutcomes = calculationOutcomeRepository.findByCalculationRequestId(nomisCalcMappingResult.crdsCalculationId!!)
    assertThat(calculationOutcomes).hasSize(1)
    assertThat(calculationOutcomes.first().calculationDateType).isEqualTo("None")
  }

  @Test
  fun `Creating a CRDS calc with a matching NOMIS reason with no equivalent to CRDS should use Other with the NOMIS description`() {
    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(
      prisonerId = PRISONER_ONE_ID,
      bookingId = PRISONER_ONE_OLD_BOOKING_ID,
      calculationDate = LocalDateTime.of(2020, 1, 3, 10, 45),
      sedCalculatedDate = LocalDate.of(2019, 6, 10),
      calculationReasonCode = "PTD",
    )
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc))

    val response = migrateAPrisoner(request, PRISONER_ONE_ID)

    val nomisCalcMappingResult = response.mappingResults.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }
    assertThat(nomisCalcMappingResult!!.crdsCalculationId).isNotNull

    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = PRISONER_ONE_OLD_BOOKING_ID, offenderNo = PRISONER_TWO_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
    prisonApi.stubGetSentencesAndOffences(PRISONER_ONE_OLD_BOOKING_ID, jsonTransformation.getAllSentenceAndOffencesJson("1")[PRISONER_ONE_ID]!!)
    stubKeyDates(aNomisCalc)

    val overview = getPrisonerOverview(PRISONER_ONE_ID)
    assertThat(overview.latestCalculation?.dates).isNotEmpty

    val calculationRequest = calculationRequestRepository.findById(nomisCalcMappingResult.crdsCalculationId!!).get()
    assertThat(calculationRequest.reasonForCalculation?.displayName).isEqualTo("Other")
    assertThat(calculationRequest.otherReasonForCalculation).isEqualTo("S244ZB Power to Detain")
  }

  @Test
  fun `Creating a CRDS calc with no matching NOMIS reason should be allowed and map to OTHER with the code used as the description, this is probably bad data`() {
    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(
      prisonerId = PRISONER_ONE_ID,
      bookingId = PRISONER_ONE_OLD_BOOKING_ID,
      calculationDate = LocalDateTime.of(2020, 1, 3, 10, 45),
      sedCalculatedDate = LocalDate.of(2019, 6, 10),
      calculationReasonCode = "blurg",
    )
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc))

    val response = migrateAPrisoner(request, PRISONER_ONE_ID)

    val nomisCalcMappingResult = response.mappingResults.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }
    assertThat(nomisCalcMappingResult!!.crdsCalculationId).isNotNull

    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = PRISONER_ONE_OLD_BOOKING_ID, offenderNo = PRISONER_TWO_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))
    prisonApi.stubGetSentencesAndOffences(PRISONER_ONE_OLD_BOOKING_ID, jsonTransformation.getAllSentenceAndOffencesJson("1")[PRISONER_ONE_ID]!!)
    stubKeyDates(aNomisCalc)

    val overview = getPrisonerOverview(PRISONER_ONE_ID)
    assertThat(overview.latestCalculation?.dates).isNotEmpty

    val calculationRequest = calculationRequestRepository.findById(nomisCalcMappingResult.crdsCalculationId!!).get()
    assertThat(calculationRequest.reasonForCalculation?.displayName).isEqualTo("Other")
    assertThat(calculationRequest.otherReasonForCalculation).isEqualTo("blurg")
  }

  @Test
  fun `Can remigrate legacy calculations for a prisoner which should remove any existing ones`() {
    val prelim = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId)

    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ONE_ID, calculationDate = LocalDateTime.of(2020, 1, 1, 10, 45))
    val aCrdsCalc = aFullyCompletedLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ONE_ID, commentText = "CRDS: ${confirmed.calculationReference}", calculationDate = LocalDateTime.of(2020, 1, 2, 15, 30))

    val firstRequest = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc, aCrdsCalc))

    val firstResponse = migrateAPrisoner(firstRequest, PRISONER_ONE_ID)

    assertThat(firstResponse.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(aNomisCalc.nomisCalculationId, null),
      LegacySentenceCalculationToCrdsMappingResult(aCrdsCalc.nomisCalculationId, confirmed.calculationRequestId),
    )

    val firstPassLegacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ONE_ID)
    assertThat(firstPassLegacySentenceCalculation).hasSize(2)
    assertThat(firstPassLegacySentenceCalculation.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }).isNotNull
    assertThat(firstPassLegacySentenceCalculation.find { it.nomisCalculationId == aCrdsCalc.nomisCalculationId }).isNotNull

    val aChangedNomisCalc = aNomisCalc.copy(nomisCalculationId = 98, prisonerId = PRISONER_ONE_ID)
    val aChangedCrdsCalc = aCrdsCalc.copy(nomisCalculationId = 99, prisonerId = PRISONER_ONE_ID, commentText = "CRDS: ${confirmed.calculationReference}")
    val request = LegacySentenceCalculationMigrationRequest(listOf(aChangedNomisCalc, aChangedCrdsCalc))

    val secondResponse = migrateAPrisoner(request, PRISONER_ONE_ID)

    assertThat(secondResponse.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(aChangedNomisCalc.nomisCalculationId, null),
      LegacySentenceCalculationToCrdsMappingResult(aChangedCrdsCalc.nomisCalculationId, confirmed.calculationRequestId),
    )

    val secondPassLegacySentenceCalculation = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ONE_ID)
    assertThat(secondPassLegacySentenceCalculation).hasSize(2)

    // the original items should've been deleted and new ones retained
    assertThat(secondPassLegacySentenceCalculation.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }).isNull()
    assertThat(secondPassLegacySentenceCalculation.find { it.nomisCalculationId == aCrdsCalc.nomisCalculationId }).isNull()
    assertThat(secondPassLegacySentenceCalculation.find { it.nomisCalculationId == aChangedNomisCalc.nomisCalculationId }).isNotNull
    assertThat(secondPassLegacySentenceCalculation.find { it.nomisCalculationId == aChangedCrdsCalc.nomisCalculationId }).isNotNull
  }

  @Test
  fun `Migration should correct the prisoner when there was a booking move before CRDS supported it and we migrate the moved from prisoner first temporarily creating an orphaned calc`() {
    // create a calc on old booking id for prisoner one
    val prelimPrisonerOneOldBookingId = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmedPrisonerOneOldBookingId = createConfirmCalculationForPrisoner(prelimPrisonerOneOldBookingId.calculationRequestId)

    // create a calc on old booking id for prisoner two
    val prelimPrisonerTwoOldBookingId = createPreliminaryCalculation(PRISONER_TWO_ID)
    val confirmedPrisonerTwoOldBookingId = createConfirmCalculationForPrisoner(prelimPrisonerTwoOldBookingId.calculationRequestId)

    // now change prisoner 1 to a new booking id and calculate again
    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = BOOKING_ID_TO_MOVE, offenderNo = PRISONER_ONE_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))

    val prelimPrisonerOneNewBookingId = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmedPrisonerOneNewBookingId = createConfirmCalculationForPrisoner(prelimPrisonerOneNewBookingId.calculationRequestId, listOf(ManuallyEnteredDate(ReleaseDateType.ROTL, SubmittedDate(21, 6, 1998))))

    // the booking is moving from prisoner 1 to prisoner 2 so migrate prisoner 1 first with the moved booking missing,
    // this simulates the worst case scenario where the moved calculation requests will be temporarily marked as orphaned
    val prisoner1MigrationResponse = migrateAPrisoner(
      LegacySentenceCalculationMigrationRequest(
        listOf(
          aMinimalLegacySentenceCalculationDto().copy(nomisCalculationId = 198, prisonerId = PRISONER_ONE_ID, bookingId = PRISONER_ONE_OLD_BOOKING_ID, commentText = "CRDS calc: ${confirmedPrisonerOneOldBookingId.calculationReference}", calculationDate = LocalDateTime.now().minusDays(3)),
        ),
      ),
      PRISONER_ONE_ID,
    )
    assertThat(prisoner1MigrationResponse.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(198, confirmedPrisonerOneOldBookingId.calculationRequestId),
    )
    val confirmedPrisonerOneOldBookingIdCalculationRequestPostPrisoner1Migration = calculationRequestRepository.findById(confirmedPrisonerOneOldBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerOneOldBookingIdCalculationRequestPostPrisoner1Migration.prisonerId).isEqualTo(PRISONER_ONE_ID)
    assertThat(confirmedPrisonerOneOldBookingIdCalculationRequestPostPrisoner1Migration.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val confirmedPrisonerOneNewBookingIdCalculationRequestPostPrisoner1Migration = calculationRequestRepository.findById(confirmedPrisonerOneNewBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerOneNewBookingIdCalculationRequestPostPrisoner1Migration.prisonerId).isEqualTo(PRISONER_ONE_ID)
    assertThat(confirmedPrisonerOneNewBookingIdCalculationRequestPostPrisoner1Migration.calculationStatus).isEqualTo(CalculationStatus.ORPHANED.name) // temporary state ensuring test simulates the issue

    val prisoner2MigrationResponse = migrateAPrisoner(
      LegacySentenceCalculationMigrationRequest(
        listOf(
          aMinimalLegacySentenceCalculationDto().copy(nomisCalculationId = 201, prisonerId = PRISONER_TWO_ID, bookingId = PRISONER_TWO_OLD_BOOKING_ID, commentText = "CRDS calc: ${confirmedPrisonerTwoOldBookingId.calculationReference}"),
          aMinimalLegacySentenceCalculationDto().copy(nomisCalculationId = 200, prisonerId = PRISONER_TWO_ID, bookingId = BOOKING_ID_TO_MOVE, commentText = "CRDS calc: ${confirmedPrisonerOneNewBookingId.calculationReference}", calculationDate = LocalDateTime.now()),
        ),
      ),
      PRISONER_TWO_ID,
    )
    assertThat(prisoner2MigrationResponse.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(201, confirmedPrisonerTwoOldBookingId.calculationRequestId),
      LegacySentenceCalculationToCrdsMappingResult(200, confirmedPrisonerOneNewBookingId.calculationRequestId),
    )

    val confirmedPrisonerTwoOldBookingIdPostPrisoner2Migration = calculationRequestRepository.findById(confirmedPrisonerTwoOldBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerTwoOldBookingIdPostPrisoner2Migration.prisonerId).isEqualTo(PRISONER_TWO_ID)
    assertThat(confirmedPrisonerTwoOldBookingIdPostPrisoner2Migration.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val confirmedPrisonerOneNewBookingIdPostPrisoner2Migration = calculationRequestRepository.findById(confirmedPrisonerOneNewBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerOneNewBookingIdPostPrisoner2Migration.prisonerId).isEqualTo(PRISONER_TWO_ID)
    assertThat(confirmedPrisonerOneNewBookingIdPostPrisoner2Migration.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)
  }

  @Test
  fun `Migration should correct the prisoner when there was a booking move before CRDS supported it and we migrate the target from prisoner first`() {
    // create a calc on old booking id for prisoner one
    val prelimPrisonerOneOldBookingId = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmedPrisonerOneOldBookingId = createConfirmCalculationForPrisoner(prelimPrisonerOneOldBookingId.calculationRequestId)

    // create a calc on old booking id for prisoner two
    val prelimPrisonerTwoOldBookingId = createPreliminaryCalculation(PRISONER_TWO_ID)
    val confirmedPrisonerTwoOldBookingId = createConfirmCalculationForPrisoner(prelimPrisonerTwoOldBookingId.calculationRequestId)

    // now change prisoner 1 to a new booking id and calculate again
    mockPrisonService.stubPrisoner(PrisonerDetails(bookingId = BOOKING_ID_TO_MOVE, offenderNo = PRISONER_ONE_ID, dateOfBirth = LocalDate.of(2000, 1, 1)))

    val prelimPrisonerOneNewBookingId = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmedPrisonerOneNewBookingId = createConfirmCalculationForPrisoner(prelimPrisonerOneNewBookingId.calculationRequestId, listOf(ManuallyEnteredDate(ReleaseDateType.ROTL, SubmittedDate(21, 6, 1998))))

    // the booking is moving from prisoner 1 to prisoner 2 and we migrate prisoner 2 first meaning there should never be an orphaned calc
    val prisoner2MigrationResponse = migrateAPrisoner(
      LegacySentenceCalculationMigrationRequest(
        listOf(
          aMinimalLegacySentenceCalculationDto().copy(nomisCalculationId = 201, prisonerId = PRISONER_TWO_ID, bookingId = PRISONER_TWO_OLD_BOOKING_ID, commentText = "CRDS calc: ${confirmedPrisonerTwoOldBookingId.calculationReference}"),
          aMinimalLegacySentenceCalculationDto().copy(
            nomisCalculationId = 200,
            prisonerId = PRISONER_TWO_ID,
            bookingId = BOOKING_ID_TO_MOVE,
            commentText = "CRDS calc: ${confirmedPrisonerOneNewBookingId.calculationReference}",
            calculationDate = LocalDateTime.now(),
          ),
        ),
      ),
      PRISONER_TWO_ID,
    )
    assertThat(prisoner2MigrationResponse.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(201, confirmedPrisonerTwoOldBookingId.calculationRequestId),
      LegacySentenceCalculationToCrdsMappingResult(200, confirmedPrisonerOneNewBookingId.calculationRequestId),
    )

    val confirmedPrisonerTwoOldBookingIdPostPrisoner2Migration = calculationRequestRepository.findById(confirmedPrisonerTwoOldBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerTwoOldBookingIdPostPrisoner2Migration.prisonerId).isEqualTo(PRISONER_TWO_ID)
    assertThat(confirmedPrisonerTwoOldBookingIdPostPrisoner2Migration.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val confirmedPrisonerOneNewBookingIdPostPrisoner2Migration = calculationRequestRepository.findById(confirmedPrisonerOneNewBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerOneNewBookingIdPostPrisoner2Migration.prisonerId).isEqualTo(PRISONER_TWO_ID)
    assertThat(confirmedPrisonerOneNewBookingIdPostPrisoner2Migration.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)

    val prisoner1MigrationResponse = migrateAPrisoner(
      LegacySentenceCalculationMigrationRequest(
        listOf(
          aMinimalLegacySentenceCalculationDto().copy(
            nomisCalculationId = 198,
            prisonerId = PRISONER_ONE_ID,
            bookingId = PRISONER_ONE_OLD_BOOKING_ID,
            commentText = "CRDS calc: ${confirmedPrisonerOneOldBookingId.calculationReference}",
            calculationDate = LocalDateTime.now().minusDays(3),
          ),
        ),
      ),
      PRISONER_ONE_ID,
    )
    assertThat(prisoner1MigrationResponse.mappingResults).containsExactlyInAnyOrder(
      LegacySentenceCalculationToCrdsMappingResult(198, confirmedPrisonerOneOldBookingId.calculationRequestId),
    )
    val confirmedPrisonerOneOldBookingIdCalculationRequestPostPrisoner1Migration = calculationRequestRepository.findById(confirmedPrisonerOneOldBookingId.calculationRequestId).get()
    assertThat(confirmedPrisonerOneOldBookingIdCalculationRequestPostPrisoner1Migration.prisonerId).isEqualTo(PRISONER_ONE_ID)
    assertThat(confirmedPrisonerOneOldBookingIdCalculationRequestPostPrisoner1Migration.calculationStatus).isEqualTo(CalculationStatus.CONFIRMED.name)
  }

  @Test
  fun `Will mark orphaned calculation requests as such post-migration`() {
    val prelim = createPreliminaryCalculation(PRISONER_ONE_ID)
    val confirmed = createConfirmCalculationForPrisoner(prelim.calculationRequestId)

    val aNomisCalc = aMinimalLegacySentenceCalculationDto().copy(prisonerId = PRISONER_ONE_ID, calculationDate = LocalDateTime.of(2020, 1, 1, 10, 45))
    val request = LegacySentenceCalculationMigrationRequest(listOf(aNomisCalc))

    val response = migrateAPrisoner(request, PRISONER_ONE_ID)

    val mappingResult = response.mappingResults.first()
    assertThat(mappingResult.nomisCalculationId).isEqualTo(aNomisCalc.nomisCalculationId)

    val legacySentenceCalculationsFromDb = legacySentenceCalculationRepository.getByPrisonerId(PRISONER_ONE_ID)
    assertThat(legacySentenceCalculationsFromDb).hasSize(1)
    assertThat(legacySentenceCalculationsFromDb.find { it.nomisCalculationId == aNomisCalc.nomisCalculationId }).isNotNull

    val confirmedCalcRequest = calculationRequestRepository.findById(confirmed.calculationRequestId).get()
    assertThat(confirmedCalcRequest.calculationStatus).isEqualTo(CalculationStatus.ORPHANED.name)
  }

  private fun stubKeyDates(calc: LegacySentenceCalculationDto) {
    mockPrisonService.stubHistoricCalculations(
      calc.prisonerId,
      listOf(
        SentenceCalculationSummary(
          bookingId = calc.bookingId,
          offenderNo = calc.prisonerId,
          offenderSentCalculationId = 987654321,
          calculationDate = LocalDateTime.now(),
          calculationReason = "NEW",
          calculatedByUserId = "user1",
          commentText = calc.commentText,
        ),
      ),
    )
    mockPrisonService.stubKeyDates(
      calc.bookingId,
      OffenderKeyDates(
        "NEW",
        LocalDateTime.now(),
        calc.commentText,
        conditionalReleaseDate = LocalDate.of(2016, 1, 6),
        topupSupervisionExpiryDate = LocalDate.of(2017, 1, 6),
        homeDetentionCurfewEligibilityDate = LocalDate.of(2015, 8, 7),
        effectiveSentenceEndDate = LocalDate.of(2016, 11, 16),
        sentenceExpiryDate = LocalDate.of(2016, 11, 6),
        licenceExpiryDate = LocalDate.of(2016, 11, 6),
        calculatedByUserId = "test-client",
      ),
    )
  }

  private fun getAllByPrisonerId(prisonerId: String) = webTestClient.get()
    .uri("/legacy-sentence-calculation/$prisonerId")
    .accept(APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__LEGACY_SENTENCE_CALCULATION__RO")))
    .exchange()
    .expectStatus().isOk
    .expectBodyList<LegacySentenceCalculationDto>()
    .returnResult().responseBody!!

  companion object {
    private const val PRISONER_ONE_ID = "default"
    private const val PRISONER_TWO_ID = "otherpris"
    private const val PRISONER_ONE_OLD_BOOKING_ID = 1L
    private const val BOOKING_ID_TO_MOVE = 2L
    private const val PRISONER_TWO_OLD_BOOKING_ID = 3L
  }
}
