package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import arrow.core.left
import arrow.core.right
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import org.springframework.http.HttpStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.client.AgencyRegisterApiClient
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacyCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aFullyCompletedLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aMinimalLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CaseLoadFunction
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CaseLoadType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.exceptions.CrdWebException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Agency
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CaseLoad
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NomisCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NormalisedSentenceAndOffence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.RestResponsePage
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SDSEarlyReleaseExclusionType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceAndOffenceWithReleaseArrangements
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceCalculationSummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.AgencyRegisterPrison
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.OffenderOffence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonApiSentenceAndOffences
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.prisonapi.model.CalculablePrisoner
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacyCalculationReasonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Optional

class PrisonServiceTest {
  private val prisonApiClient = mock<PrisonApiClient>()
  private val releaseArrangementLookupService = mock<ReleaseArrangementLookupService>()
  private val legacyCalculationReasonRepository = mock<LegacyCalculationReasonRepository>()
  private val legacySentenceCalculationRepository = mock<LegacySentenceCalculationRepository>()
  private val agencyRegisterApiClient = mock<AgencyRegisterApiClient>()

  @Test
  fun `getCurrentUserPrisonsList should exclude prisons where the establishment is KTI`() {
    val caseLoads = arrayListOf(
      CaseLoad("ABC", "Description 1", CaseLoadType.INST, CaseLoadFunction.GENERAL, true),
      CaseLoad("KTI", "Description 2", CaseLoadType.INST, CaseLoadFunction.GENERAL, false),
      CaseLoad("XYZ", "Description 3", CaseLoadType.INST, CaseLoadFunction.GENERAL, true),
    )

    whenever(prisonApiClient.getCurrentUserCaseLoads()).thenReturn(caseLoads)

    val result = getPrisonService().getCurrentUserPrisonsList()

    assertThat(result).containsExactlyInAnyOrder("ABC", "XYZ")
    assertThat(result).doesNotContain("KTI")
  }

  @Test
  fun `The request to fetch Calculable Prisoners is sent once per page until the last page is retrieved`() {
    whenever(prisonApiClient.getCalculablePrisonerByPrison("LEI", 0)).thenReturn(firstPage)
    whenever(prisonApiClient.getCalculablePrisonerByPrison("LEI", 1)).thenReturn(secondPage)

    getPrisonService().getCalculablePrisonerByPrison("LEI")

    verify(prisonApiClient).getCalculablePrisonerByPrison("LEI", 0)
    verify(prisonApiClient).getCalculablePrisonerByPrison("LEI", 1)
    verifyNoMoreInteractions(prisonApiClient)
  }

  @Test
  fun `should get prison name using agencies by type INST when feature toggle is off`() {
    val prisonApiAgencies = listOf(Agency("LWI", "Lewes (HMP)"), Agency("RSI", "Risley (HMP)"))
    whenever(prisonApiClient.getAgenciesByType("INST")).thenReturn(prisonApiAgencies)
    val returnedAgencies = getPrisonService(FeatureToggles(useAgencyRegisterForPrisonNames = false)).getPrisonNames()

    assertThat(returnedAgencies).isEqualTo(prisonApiAgencies)
  }

  @Test
  fun `should get prison name using agency register when feature toggle is on`() {
    val expected = listOf(Agency("LWI", "Lewes (HMP)"), Agency("RSI", "Risley (HMP)"))
    val agencyRegisterPrisons = listOf(AgencyRegisterPrison("LWI", "Lewes (HMP)", true), AgencyRegisterPrison("RSI", "Risley (HMP)", true))
    whenever(agencyRegisterApiClient.getActivePrisons()).thenReturn(agencyRegisterPrisons)
    val returnedAgencies = getPrisonService(FeatureToggles(useAgencyRegisterForPrisonNames = true)).getPrisonNames()

    assertThat(returnedAgencies).isEqualTo(expected)
  }

  @Test
  fun `should get offender key dates from prison API if feature toggle is off`() {
    val bookingId = 123456L
    val expected = OffenderKeyDates(reasonCode = "NEW", calculatedAt = LocalDateTime.now(), calculatedByUserId = "username")
    whenever(prisonApiClient.getOffenderKeyDates(bookingId)).thenReturn(expected.right())
    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = false)).getOffenderKeyDates(bookingId)
    assertThat(keyDates).isEqualTo(expected.right())
  }

  @Test
  fun `should get offender key dates from CRDS db if feature toggle is on`() {
    val bookingId = 123456L
    val entity = LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto(), null)

    whenever(legacySentenceCalculationRepository.findFirstByBookingIdOrderByCalculationDateDesc(bookingId)).thenReturn(entity)

    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getOffenderKeyDates(bookingId)

    assertThat(keyDates).isEqualTo(entity.toOffenderKeyDates().right())

    verify(prisonApiClient, never()).getOffenderKeyDates(bookingId)
  }

  @Test
  fun `should handle no calculations for booking id when getting offender key dates from CRDS db if feature toggle is on`() {
    val bookingId = 123456L

    whenever(legacySentenceCalculationRepository.findFirstByBookingIdOrderByCalculationDateDesc(bookingId)).thenReturn(null)

    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getOffenderKeyDates(bookingId)
    assertThat(keyDates).isEqualTo("Booking (123456) not found or has no calculations".left())

    verify(prisonApiClient, never()).getOffenderKeyDates(bookingId)
  }

  @Test
  fun `should get offender key dates for bookings from CRDS db in one query if feature toggle is on`() {
    val withCalculation = LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto(), null).copy(bookingId = 123456L)
    val withoutCalculation = 7654321L
    whenever(legacySentenceCalculationRepository.findLatestByBookingIdIn(listOf(withCalculation.bookingId, withoutCalculation))).thenReturn(listOf(withCalculation))

    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getLatestOffenderKeyDates(listOf(withCalculation.bookingId, withoutCalculation))

    assertThat(keyDates).isEqualTo(
      mapOf(
        withCalculation.bookingId to withCalculation.toOffenderKeyDates(),
        withoutCalculation to null,
      ),
    )
    verify(legacySentenceCalculationRepository).findLatestByBookingIdIn(listOf(withCalculation.bookingId, withoutCalculation))
    verify(prisonApiClient, never()).getOffenderKeyDates(any<Long>())
  }

  @Test
  fun `should get offender key dates for bookings from prison API if feature toggle is off`() {
    val firstBookingId = 123456L
    val secondBookingId = 7654321L
    val expected = OffenderKeyDates(reasonCode = "NEW", calculatedAt = LocalDateTime.now(), calculatedByUserId = "username")
    whenever(prisonApiClient.getOffenderKeyDates(firstBookingId)).thenReturn(expected.right())
    whenever(prisonApiClient.getOffenderKeyDates(secondBookingId)).thenReturn("Booking ($secondBookingId) not found or has no calculations".left())

    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = false)).getLatestOffenderKeyDates(listOf(firstBookingId, secondBookingId))

    assertThat(keyDates).isEqualTo(mapOf(firstBookingId to expected, secondBookingId to null))
    verify(legacySentenceCalculationRepository, never()).findLatestByBookingIdIn(any())
  }

  @Test
  fun `should fail the booking lookup when prison API cannot load a booking`() {
    val bookingId = 123456L
    whenever(prisonApiClient.getOffenderKeyDates(bookingId)).thenReturn("Booking ($bookingId) could not be loaded for an unknown reason. Status 500".left())

    val exception = assertThrows<CrdWebException> {
      getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = false)).getLatestOffenderKeyDates(listOf(bookingId))
    }

    assertThat(exception.status).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
  }

  @Test
  fun `should get offender key dates by using offender sent calc id with feature toggle off`() {
    val offenderSentCalcId = 123456L
    val expected = OffenderKeyDates(reasonCode = "NEW", calculatedAt = LocalDateTime.now(), calculatedByUserId = "username")
    whenever(prisonApiClient.getNOMISOffenderKeyDates(offenderSentCalcId)).thenReturn(expected.right())
    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = false)).getNOMISOffenderKeyDates(offenderSentCalcId)
    assertThat(keyDates).isEqualTo(expected.right())
  }

  @Test
  fun `should get offender key dates by using offender sent calc id with feature toggle on`() {
    val offenderSentCalcId = 123456L
    val entity = LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto(), null)
    whenever(legacySentenceCalculationRepository.findById(offenderSentCalcId)).thenReturn(Optional.of(entity))
    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getNOMISOffenderKeyDates(offenderSentCalcId)
    assertThat(keyDates).isEqualTo(entity.toOffenderKeyDates().right())

    verify(prisonApiClient, never()).getNOMISOffenderKeyDates(offenderSentCalcId)
  }

  @Test
  fun `should handle offender key dates by using offender sent calc id not found with feature toggle on`() {
    val offenderSentCalcId = 123456L
    whenever(legacySentenceCalculationRepository.findById(offenderSentCalcId)).thenReturn(Optional.empty())
    val keyDates = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getNOMISOffenderKeyDates(offenderSentCalcId)
    assertThat(keyDates).isEqualTo("Offender Key Dates for offenderSentCalcId ($offenderSentCalcId) not found".left())

    verify(prisonApiClient, never()).getNOMISOffenderKeyDates(offenderSentCalcId)
  }

  @Test
  fun `should get calculation history for an offender with feature toggle off`() {
    val prisonId = "G0127UG"
    val sentenceCalculationSummary = SentenceCalculationSummary(47, prisonId, 28, LocalDateTime.now(), "comment", "Lodged warrant", "user")
    whenever(prisonApiClient.getCalculationsForAPrisonerId(prisonId)).thenReturn(listOf(sentenceCalculationSummary))

    val history = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = false)).getCalculationsForAPrisonerId(prisonId)

    assertThat(history).isNotNull()
    assertThat(history).containsExactly(sentenceCalculationSummary)
  }

  @Test
  fun `should get calculation history for an offender with feature toggle on`() {
    val prisonId = "G0127UG"
    val bookingId = 1234L
    whenever(prisonApiClient.getOffenderDetail(prisonId)).thenReturn(
      PrisonerDetails(
        bookingId = bookingId,
        offenderNo = prisonId,
        dateOfBirth = LocalDate.now(),
      ),
    )
    whenever(legacySentenceCalculationRepository.findByPrisonerIdAndBookingIdOrderByCalculationDateDesc(prisonId, bookingId)).thenReturn(
      listOf(
        LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto().copy(prisonerId = prisonId, bookingId = bookingId), null),
        LegacySentenceCalculation.fromDto(aFullyCompletedLegacySentenceCalculationDto().copy(prisonerId = prisonId, bookingId = bookingId), null),
      ),
    )

    val history = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getCalculationsForAPrisonerId(prisonId)

    assertThat(history).isNotNull()
    assertThat(history).containsExactly(
      SentenceCalculationSummary(bookingId, prisonId, 1, LocalDateTime.of(2020, 1, 2, 15, 30), null, "NEW", "FRED"),
      SentenceCalculationSummary(bookingId, prisonId, 2, LocalDateTime.of(2020, 1, 2, 15, 30), "Some comment", "NEW", "CREATOR"),
    )

    verify(prisonApiClient, never()).getCalculationsForAPrisonerId(prisonId)
  }

  @Test
  fun `should get NOMIS calc reasons from prison API if feature toggle off`() {
    val expected = listOf(NomisCalculationReason("NEW", "New"), NomisCalculationReason("UPDATE", "Update"))
    whenever(prisonApiClient.getNOMISCalcReasons()).thenReturn(expected)

    val actual = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = false)).getNOMISCalcReasons()

    assertThat(actual).isEqualTo(expected)

    verify(legacyCalculationReasonRepository, never()).findAll()
  }

  @Test
  fun `should get NOMIS calc reasons from CRDS db if feature toggle on`() {
    val expected = listOf(NomisCalculationReason("NEW", "New"), NomisCalculationReason("UPDATE", "Update"))
    whenever(legacyCalculationReasonRepository.findAll()).thenReturn(
      listOf(
        LegacyCalculationReason(1, "NEW", "New", null),
        LegacyCalculationReason(2, "UPDATE", "Update", null),
      ),
    )

    val actual = getPrisonService(FeatureToggles(useCrdsAsSourceOfDates = true)).getNOMISCalcReasons()

    assertThat(actual).isEqualTo(expected)

    verify(prisonApiClient, never()).getNOMISCalcReasons()
  }

  @Test
  fun `should normalise sentence and offences`() {
    val offence1 = OffenderOffence(1L, LocalDate.of(2015, 1, 1), null, "ADIMP", "description", listOf("A"))
    val offence2 = OffenderOffence(2L, LocalDate.of(2015, 2, 2), null, "ADIMP", "description", listOf("A"))
    val prisonApiSentencesAndOffences = listOf(
      PrisonApiSentenceAndOffences(
        1,
        1,
        1,
        1,
        null,
        "A",
        "A",
        "LIFE",
        "",
        LocalDate.now(),
        offences = listOf(offence1, offence2),
      ),
    )
    val normalisedOffences = listOf(
      NormalisedSentenceAndOffence(
        1,
        1,
        1,
        1,
        null,
        "A",
        "A",
        "LIFE",
        "",
        LocalDate.now(),
        offence = offence1,
        caseReference = null,
        courtId = null,
        courtDescription = null,
        courtTypeCode = null,
        fineAmount = null,
        terms = emptyList(),
        revocationDates = emptyList(),
      ),
      NormalisedSentenceAndOffence(
        1,
        1,
        1,
        1,
        null,
        "A",
        "A",
        "LIFE",
        "",
        LocalDate.now(),
        offence = offence2,
        caseReference = null,
        courtId = null,
        courtDescription = null,
        courtTypeCode = null,
        fineAmount = null,
        terms = emptyList(),
        revocationDates = emptyList(),
      ),

    )

    val withReleaseArrangements = normalisedOffences.map {
      SentenceAndOffenceWithReleaseArrangements(
        it,
        isSdsPlus = false,
        isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
        hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
      )
    }
    whenever(prisonApiClient.getSentencesAndOffences(1)).thenReturn(prisonApiSentencesAndOffences)
    whenever(releaseArrangementLookupService.populateReleaseArrangements(normalisedOffences)).thenReturn(withReleaseArrangements)
    assertThat(getPrisonService().getSentencesAndOffences(1, true)).isEqualTo(withReleaseArrangements)
  }

  @Test
  fun `should include only active sentences if requested`() {
    val offence1 = OffenderOffence(1L, LocalDate.of(2015, 1, 1), null, "ADIMP", "description", listOf("A"))
    val offence2 = OffenderOffence(2L, LocalDate.of(2015, 2, 2), null, "ADIMP", "description", listOf("NOTA"))
    val prisonApiSentenceAndOffences1 = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "A",
      "A",
      "LIFE",
      "",
      LocalDate.now(),
      offences = listOf(offence1),
    )
    val prisonApiSentenceAndOffences2 = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "NOTA",
      "A",
      "LIFE",
      "",
      LocalDate.now(),
      offences = listOf(offence2),
    )

    val activeOffence = NormalisedSentenceAndOffence(prisonApiSentenceAndOffences1, offence1)

    whenever(prisonApiClient.getSentencesAndOffences(1)).thenReturn(listOf(prisonApiSentenceAndOffences1, prisonApiSentenceAndOffences2))
    whenever(releaseArrangementLookupService.populateReleaseArrangements(listOf(activeOffence))).thenReturn(
      listOf(
        SentenceAndOffenceWithReleaseArrangements(
          source = activeOffence,
          isSdsPlus = false,
          isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
          hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
        ),
      ),
    )
    assertThat(getPrisonService().getSentencesAndOffences(1, true)).isEqualTo(
      listOf(
        SentenceAndOffenceWithReleaseArrangements(
          source = activeOffence,
          isSdsPlus = false,
          isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
          hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
        ),
      ),
    )
  }

  @Test
  fun `should not filter inactive sentences if requested`() {
    val offence1 = OffenderOffence(1L, LocalDate.of(2015, 1, 1), null, "ADIMP", "description", listOf("A"))
    val offence2 = OffenderOffence(2L, LocalDate.of(2015, 2, 2), null, "ADIMP", "description", listOf("NOTA"))
    val prisonApiSentenceAndOffences1 = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "A",
      "A",
      "LIFE",
      "",
      LocalDate.now(),
      offences = listOf(offence1),
    )
    val prisonApiSentenceAndOffences2 = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "NOTA",
      "A",
      "LIFE",
      "",
      LocalDate.now(),
      offences = listOf(offence2),
    )

    val activeOffence = NormalisedSentenceAndOffence(prisonApiSentenceAndOffences1, offence1)
    val inactiveOffence = NormalisedSentenceAndOffence(prisonApiSentenceAndOffences2, offence2)

    whenever(prisonApiClient.getSentencesAndOffences(1)).thenReturn(listOf(prisonApiSentenceAndOffences1, prisonApiSentenceAndOffences2))
    whenever(releaseArrangementLookupService.populateReleaseArrangements(listOf(activeOffence, inactiveOffence))).thenReturn(
      listOf(
        SentenceAndOffenceWithReleaseArrangements(
          source = activeOffence,
          isSdsPlus = false,
          isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
          hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
        ),
        SentenceAndOffenceWithReleaseArrangements(
          source = inactiveOffence,
          isSdsPlus = false,
          isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
          hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
        ),
      ),
    )
    assertThat(getPrisonService().getSentencesAndOffences(1, false)).isEqualTo(
      listOf(
        SentenceAndOffenceWithReleaseArrangements(
          source = activeOffence,
          isSdsPlus = false,
          isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
          hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
        ),
        SentenceAndOffenceWithReleaseArrangements(
          source = inactiveOffence,
          isSdsPlus = false,
          isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
          hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
        ),
      ),
    )
  }

  @Test
  fun `Should get earliest sentence date of active sentences by booking id`() {
    val offence1 = OffenderOffence(1L, LocalDate.of(2015, 1, 1), null, "ADIMP", "description", listOf("A"))
    val offence2 = OffenderOffence(2L, LocalDate.of(2015, 2, 2), null, "ADIMP", "description", listOf("NOTA"))
    val offence3 = OffenderOffence(3L, LocalDate.of(2015, 3, 3), null, "ADIMP", "description", listOf("A"))
    val latest = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "A",
      "A",
      "LIFE",
      "",
      LocalDate.of(2015, 1, 1),
      offences = listOf(offence1),
    )
    val earliestButInactive = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "NOTA",
      "A",
      "LIFE",
      "",
      LocalDate.of(2013, 1, 1),
      offences = listOf(offence2),
    )
    val earliestActive = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "A",
      "A",
      "LIFE",
      "",
      LocalDate.of(2014, 1, 1),
      offences = listOf(offence3),
    )

    whenever(prisonApiClient.getSentencesAndOffences(1)).thenReturn(listOf(latest, earliestButInactive, earliestActive))
    assertThat(getPrisonService().getEarliestSentenceDate(1)).isEqualTo(LocalDate.of(2014, 1, 1))
  }

  @Test
  fun `Should get null for earliest sentence date if there are no active sentences`() {
    val offence = OffenderOffence(2L, LocalDate.of(2015, 2, 2), null, "ADIMP", "description", listOf("NOTA"))
    val inactive = PrisonApiSentenceAndOffences(
      1,
      1,
      1,
      1,
      null,
      "NOTA",
      "A",
      "LIFE",
      "",
      LocalDate.of(2013, 1, 1),
      offences = listOf(offence),
    )

    whenever(prisonApiClient.getSentencesAndOffences(1)).thenReturn(listOf(inactive))
    assertThat(getPrisonService().getEarliestSentenceDate(1)).isNull()
  }

  private fun getPrisonService(featureToggles: FeatureToggles = FeatureToggles()) = PrisonService(prisonApiClient, releaseArrangementLookupService, legacyCalculationReasonRepository, legacySentenceCalculationRepository, agencyRegisterApiClient, featureToggles)

  companion object {

    val firstPage = RestResponsePage<CalculablePrisoner>(
      content = emptyList(),
      totalElements = 2,
      size = 1,
      number = 0,
    )

    val secondPage = RestResponsePage<CalculablePrisoner>(
      content = emptyList(),
      totalElements = 2,
      size = 1,
      number = 1,
    )
  }
}
