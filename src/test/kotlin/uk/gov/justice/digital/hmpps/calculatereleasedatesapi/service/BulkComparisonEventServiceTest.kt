package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.same
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.TestUtil
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationOutcome
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.Comparison
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.ComparisonPerson
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculationTest.Companion.aMinimalLegacySentenceCalculationDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CalculationStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ComparisonStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ComparisonType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.AdjustmentsSourceData
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculatedReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationUserInputs
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.MismatchType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NormalisedSentenceAndOffence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SDSEarlyReleaseExclusionType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceAndOffenceWithReleaseArrangements
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.CalculationSourceData
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.OffenderOffence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.SentenceCalculationType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.SentenceCalcDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationReasonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationRequestRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ComparisonPersonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ComparisonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.eligibility.ErsedEligibilityService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.eligibility.ErsedEligibilityService.ErsedEligibility
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.service.ValidationService
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Optional
import java.util.UUID

class BulkComparisonEventServiceTest {
  private val prisonService: PrisonService = mock()
  private val calculationSourceDataService: CalculationSourceDataService = mock()
  private val calculationReasonRepository: CalculationReasonRepository = mock()
  private val calculationTransactionalService: CalculationTransactionalService = mock()
  private val comparisonRepository: ComparisonRepository = mock()
  private val comparisonPersonRepository: ComparisonPersonRepository = mock()
  private val objectMapper: ObjectMapper = TestUtil.objectMapper()
  private val ersedEligibilityService: ErsedEligibilityService = mock()
  private val bookingService: BookingService = mock()
  private val validationService: ValidationService = mock()
  private val calculationRequestRepository: CalculationRequestRepository = mock()
  private val legacySentenceCalculationRepository: LegacySentenceCalculationRepository = mock()

  private val bookingId = 999L
  private val body = BulkComparisonMessageBody(
    comparisonId = 1L,
    personId = "A1234BC",
    username = "FOO",
    establishment = null,
  )
  private val comparison = Comparison(
    id = 1,
    comparisonReference = UUID.randomUUID(),
    comparisonShortReference = "ABCD1234",
    criteria = objectMapper.createObjectNode(),
    prison = null,
    comparisonType = ComparisonType.MANUAL,
    calculatedAt = LocalDateTime.now(),
    calculatedByUsername = "FOO",
    comparisonStatus = ComparisonStatus.PROCESSING,
  )
  private val calculationReason = CalculationReason(
    id = 1L,
    isActive = false,
    isOther = false,
    displayName = "Reason",
    isBulk = true,
    nomisReason = null,
    nomisComment = null,
    displayRank = null,
    useForApprovedDates = false,
    eligibleForPreviouslyRecordedSled = false,
    requiresFurtherDetail = false,
    furtherDetailDescription = null,
    isSecondCheck = false,
  )
  private val blankSentenceCalcDates = SentenceCalcDates(
    sentenceExpiryCalculatedDate = null,
    sentenceExpiryOverrideDate = null,
    automaticReleaseDate = null,
    automaticReleaseOverrideDate = null,
    conditionalReleaseDate = null,
    conditionalReleaseOverrideDate = null,
    nonParoleDate = null,
    nonParoleOverrideDate = null,
    postRecallReleaseDate = null,
    postRecallReleaseOverrideDate = null,
    licenceExpiryCalculatedDate = null,
    licenceExpiryOverrideDate = null,
    homeDetentionCurfewEligibilityCalculatedDate = null,
    homeDetentionCurfewEligibilityOverrideDate = null,
    paroleEligibilityCalculatedDate = null,
    paroleEligibilityOverrideDate = null,
    homeDetentionCurfewActualDate = null,
    actualParoleDate = null,
    releaseOnTemporaryLicenceDate = null,
    earlyRemovalSchemeEligibilityDate = null,
    tariffEarlyRemovalSchemeEligibilityDate = null,
    tariffDate = null,
    etdCalculatedDate = null,
    etdOverrideDate = null,
    mtdCalculatedDate = null,
    mtdOverrideDate = null,
    ltdCalculatedDate = null,
    ltdOverrideDate = null,
    topupSupervisionExpiryCalculatedDate = null,
    topupSupervisionExpiryOverrideDate = null,
    dtoPostRecallReleaseDate = null,
    dtoPostRecallReleaseDateOverride = null,
    effectiveSentenceEndDate = null,
  )

  @ParameterizedTest
  @CsvSource(
    "true",
    "false",
  )
  fun `should not calculate ersed if there wasn't one before`(useCrdsAsSourceOfDates: Boolean) {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = blankSentenceCalcDates.copy(earlyRemovalSchemeEligibilityDate = null),
    )
    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any()))
      .thenReturn(CalculatedReleaseDates(emptyMap(), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(CalculationRequest(id = 1000L, calculationType = CalculationType.CALCULATED)))

    service(FeatureToggles(useCrdsAsSourceOfDates = useCrdsAsSourceOfDates)).handleBulkComparisonMessage(InternalMessage(body))

    val calculationInputsCaptor = argumentCaptor<CalculationUserInputs>()
    verify(validationService).validate(any(), calculationInputsCaptor.capture(), any())
    assertThat(calculationInputsCaptor.firstValue.calculateErsed).isFalse()
    verify(ersedEligibilityService, never()).sentenceIsEligible(any())
  }

  @ParameterizedTest
  @CsvSource(
    "true",
    "false",
  )
  fun `should not calculate ersed if there was one before but they are not eligible`(useCrdsAsSourceOfDates: Boolean) {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = blankSentenceCalcDates.copy(earlyRemovalSchemeEligibilityDate = LocalDate.of(2025, 1, 1)),
    )
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.CALCULATED, calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.now(), ReleaseDateType.ERSED.name)))
    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any()))
      .thenReturn(CalculatedReleaseDates(emptyMap(), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null))
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(false, "foo"))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))

    service(FeatureToggles(useCrdsAsSourceOfDates = useCrdsAsSourceOfDates)).handleBulkComparisonMessage(InternalMessage(body))

    val calculationInputsCaptor = argumentCaptor<CalculationUserInputs>()
    verify(validationService).validate(any(), calculationInputsCaptor.capture(), any())
    assertThat(calculationInputsCaptor.firstValue.calculateErsed).isFalse()
    verify(ersedEligibilityService).sentenceIsEligible(bookingId)
  }

  @ParameterizedTest
  @CsvSource(
    "true",
    "false",
  )
  fun `should calculate ersed if there was one before and they are eligible`(useCrdsAsSourceOfDates: Boolean) {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = blankSentenceCalcDates.copy(earlyRemovalSchemeEligibilityDate = LocalDate.of(2025, 1, 1)),
    )
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.CALCULATED, calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.now(), ReleaseDateType.ERSED.name)))
    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any()))
      .thenReturn(CalculatedReleaseDates(emptyMap(), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null))
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))

    service(FeatureToggles(useCrdsAsSourceOfDates = useCrdsAsSourceOfDates)).handleBulkComparisonMessage(InternalMessage(body))

    val calculationInputsCaptor = argumentCaptor<CalculationUserInputs>()
    verify(validationService).validate(any(), calculationInputsCaptor.capture(), any())
    assertThat(calculationInputsCaptor.firstValue.calculateErsed).isTrue()
    verify(ersedEligibilityService).sentenceIsEligible(bookingId)
  }

  @Test
  fun `should handle previous calculation being imported from NOMIS and there being a difference`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.ENTERED_IN_NOMIS, calculationOutcomes = calculationOutcomes)
    val legacySentenceCalculation = LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto().copy(sedCalculatedDate = LocalDate.of(2000, 1, 1)), null)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 2)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))
    whenever(legacySentenceCalculationRepository.findByCalculationRequestId(1000L)).thenReturn(legacySentenceCalculation)

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isFalse
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.RELEASE_DATES_MISMATCH)
  }

  @Test
  fun `should handle previous calculation being imported from NOMIS and there being a difference because of an override`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.ENTERED_IN_NOMIS, calculationOutcomes = calculationOutcomes)
    val legacySentenceCalculation = LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto().copy(sedCalculatedDate = LocalDate.of(2000, 1, 1), sedOverriddenDate = LocalDate.of(2000, 1, 2)), null)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 1)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))
    whenever(legacySentenceCalculationRepository.findByCalculationRequestId(1000L)).thenReturn(legacySentenceCalculation)

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isFalse
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.RELEASE_DATES_MISMATCH)
  }

  @Test
  fun `should handle previous calculation being imported from NOMIS and there being no difference except TUSED`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name), CalculationOutcome(100L, 1000L, LocalDate.of(2022, 2, 2), ReleaseDateType.TUSED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.ENTERED_IN_NOMIS, calculationOutcomes = calculationOutcomes)
    val legacySentenceCalculation = LegacySentenceCalculation.fromDto(aMinimalLegacySentenceCalculationDto().copy(sedCalculatedDate = LocalDate.of(2000, 1, 1), tusedCalculatedDate = LocalDate.of(2022, 2, 2)), null)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 1), ReleaseDateType.TUSED to LocalDate.of(1999, 9, 9)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))
    whenever(legacySentenceCalculationRepository.findByCalculationRequestId(1000L)).thenReturn(legacySentenceCalculation)

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isTrue
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.NONE)
  }

  @Test
  fun `should handle previous calculation being from CRDS and there being a difference`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.CALCULATED, calculationOutcomes = calculationOutcomes)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 2)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isFalse
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.RELEASE_DATES_MISMATCH)
  }

  @Test
  fun `should handle previous calculation being from CRDS and there being no difference except TUSED`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name), CalculationOutcome(100L, 1000L, LocalDate.of(2022, 2, 2), ReleaseDateType.TUSED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.CALCULATED, calculationOutcomes = calculationOutcomes)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 1), ReleaseDateType.TUSED to LocalDate.of(2022, 5, 6)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isTrue
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.NONE)
  }

  @Test
  fun `should handle previous calculation being a genuine override from CRDS and there being a difference even if the originally calculated date is the same`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.GENUINE_OVERRIDE, calculationOutcomes = calculationOutcomes, overridesCalculationRequestId = 1234L)
    val overriddenCalculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 2), ReleaseDateType.SED.name))
    val overriddenCalculationRequest = CalculationRequest(id = 1234L, calculationType = CalculationType.CALCULATED, calculationOutcomes = overriddenCalculationOutcomes)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 2)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))
    whenever(calculationRequestRepository.findById(1234L)).thenReturn(Optional.of(overriddenCalculationRequest))

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isFalse
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.RELEASE_DATES_MISMATCH)
  }

  @Test
  fun `should handle previous calculation being a genuine override from CRDS and there being no difference except TUSED even if the originally calculated date is the different`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = null,
    )
    val calculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 2), ReleaseDateType.SED.name), CalculationOutcome(100L, 1000L, LocalDate.of(2022, 2, 2), ReleaseDateType.TUSED.name))
    val calculationRequest = CalculationRequest(id = 1000L, calculationType = CalculationType.GENUINE_OVERRIDE, calculationOutcomes = calculationOutcomes, overridesCalculationRequestId = 1234L)
    val overriddenCalculationOutcomes = listOf(CalculationOutcome(99L, 1000L, LocalDate.of(2000, 1, 1), ReleaseDateType.SED.name), CalculationOutcome(100L, 1000L, LocalDate.of(2022, 2, 3), ReleaseDateType.TUSED.name))
    val overriddenCalculationRequest = CalculationRequest(id = 1234L, calculationType = CalculationType.CALCULATED, calculationOutcomes = overriddenCalculationOutcomes)
    val calculatedReleaseDates = CalculatedReleaseDates(mapOf(ReleaseDateType.SED to LocalDate.of(2000, 1, 2), ReleaseDateType.TUSED to LocalDate.of(2022, 6, 7)), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null)

    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(emptyList(), prisonerDetails, AdjustmentsSourceData(adjustmentsApiData = emptyList()), emptyList(), null),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any())).thenReturn(calculatedReleaseDates)
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))
    whenever(calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(any(), any())).thenReturn(Optional.of(calculationRequest))
    whenever(calculationRequestRepository.findById(1234L)).thenReturn(Optional.of(overriddenCalculationRequest))

    service(FeatureToggles(useCrdsAsSourceOfDates = true)).handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPersonCaptor = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPersonCaptor.capture())
    val comparisonPerson = comparisonPersonCaptor.firstValue
    assertThat(comparisonPerson.isMatch).describedAs("isMatch").isTrue
    assertThat(comparisonPerson.mismatchType).isEqualTo(MismatchType.NONE)
  }

  @Test
  fun `should mark the comparison person with indeterminate sentences`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = blankSentenceCalcDates.copy(earlyRemovalSchemeEligibilityDate = LocalDate.of(2025, 1, 1)),
    )
    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(
        listOf(
          SentenceAndOffenceWithReleaseArrangements(
            source = BASE_DETERMINATE_SENTENCE.copy(sentenceCalculationType = SentenceCalculationType.TWENTY.name),
            isSdsPlus = false,
            isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
            hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
          ),
          SentenceAndOffenceWithReleaseArrangements(
            source = BASE_DETERMINATE_SENTENCE,
            isSdsPlus = false,
            isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
            hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
          ),
        ),
        prisonerDetails,
        AdjustmentsSourceData(adjustmentsApiData = emptyList()),
        emptyList(),
        null,
      ),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any()))
      .thenReturn(CalculatedReleaseDates(emptyMap(), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null))
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))

    service().handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPerson = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPerson.capture())
    assertThat(comparisonPerson.firstValue.hasIndeterminateSentences).isTrue
  }

  @Test
  fun `should mark the comparison person with no indeterminate sentences`() {
    val prisonerDetails = PrisonerDetails(
      bookingId = bookingId,
      offenderNo = body.personId,
      dateOfBirth = LocalDate.of(1982, 6, 15),
      firstName = "Zimmy",
      lastName = "Cnys",
      sentenceDetail = blankSentenceCalcDates.copy(earlyRemovalSchemeEligibilityDate = LocalDate.of(2025, 1, 1)),
    )
    whenever(comparisonRepository.findById(1L)).thenReturn(Optional.of(comparison))
    whenever(calculationReasonRepository.findTopByIsBulkTrue()).thenReturn(Optional.of(calculationReason))
    whenever(comparisonPersonRepository.findByComparisonIdAndPerson(body.comparisonId, body.personId)).thenReturn(emptyList())
    whenever(prisonService.getOffenderDetail(body.personId)).thenReturn(prisonerDetails)
    whenever(calculationSourceDataService.getCalculationSourceData(same(prisonerDetails), any(), any())).thenReturn(
      CalculationSourceData(
        listOf(
          SentenceAndOffenceWithReleaseArrangements(
            source = BASE_DETERMINATE_SENTENCE,
            isSdsPlus = false,
            isSDSPlusEligibleSentenceTypeLengthAndOffence = false,
            hasAnSDSExclusion = SDSEarlyReleaseExclusionType.NO,
          ),
        ),
        prisonerDetails,
        AdjustmentsSourceData(adjustmentsApiData = emptyList()),
        emptyList(),
        null,
      ),
    )
    whenever(validationService.validate(any(), any(), any()))
      .thenReturn(emptyList())
    whenever(bookingService.getBooking(any())).thenReturn(mock())
    whenever(calculationTransactionalService.calculate(any(), any(), any(), any(), any(), isNull(), isNull(), any(), isNull(), any()))
      .thenReturn(CalculatedReleaseDates(emptyMap(), 1L, 1L, "ASD", CalculationStatus.BULK, calculationReference = UUID.randomUUID(), calculationReason = null, calculationDate = LocalDate.now(), calculationOutput = null))
    whenever(ersedEligibilityService.sentenceIsEligible(bookingId)).thenReturn(ErsedEligibility(true))

    service().handleBulkComparisonMessage(InternalMessage(body))

    val comparisonPerson = argumentCaptor<ComparisonPerson>()
    verify(comparisonPersonRepository).save(comparisonPerson.capture())
    assertThat(comparisonPerson.firstValue.hasIndeterminateSentences).isFalse
  }

  private fun service(featureToggles: FeatureToggles = FeatureToggles()) = BulkComparisonEventHandlerService(
    prisonService,
    calculationSourceDataService,
    calculationReasonRepository,
    calculationTransactionalService,
    comparisonRepository,
    comparisonPersonRepository,
    objectMapper,
    ersedEligibilityService,
    validationService,
    bookingService,
    featureToggles,
    calculationRequestRepository,
    legacySentenceCalculationRepository,
  )

  companion object {
    private val BASE_DETERMINATE_SENTENCE = NormalisedSentenceAndOffence(
      bookingId = 999L,
      sentenceSequence = 1,
      lineSequence = 1,
      caseSequence = 1,
      sentenceDate = LocalDate.of(2022, 1, 1),
      sentenceStatus = "IMP",
      sentenceCategory = "CAT",
      sentenceCalculationType = SentenceCalculationType.ADIMP.name,
      sentenceTypeDescription = "ADMIP",
      terms = emptyList(),
      offence = OffenderOffence(1L, LocalDate.of(2015, 1, 1), null, "ADIMP_ORA", "description", listOf("A")),
      caseReference = null,
      fineAmount = null,
      courtId = null,
      courtDescription = null,
      courtTypeCode = null,
      consecutiveToSequence = null,
      revocationDates = emptyList(),
    )
  }
}
