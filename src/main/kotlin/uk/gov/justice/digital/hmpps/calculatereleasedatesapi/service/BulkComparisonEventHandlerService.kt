package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.persistence.EntityNotFoundException
import org.apache.commons.text.WordUtils
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.reactive.function.client.WebClientResponseException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationOutcome
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.Comparison
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.ComparisonPerson
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CalculationStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ComparisonStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ComparisonType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculatedReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationUserInputs
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Mismatch
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.MismatchType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.CalculationSourceData
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.SentenceCalculationType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationReasonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.CalculationRequestRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ComparisonPersonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.ComparisonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.eligibility.ErsedEligibilityService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationCode
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationMessage
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationOrder
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.service.ValidationService
import java.time.LocalDate
import kotlin.jvm.optionals.getOrElse
import kotlin.jvm.optionals.getOrNull

@Service
class BulkComparisonEventHandlerService(
  private val prisonService: PrisonService,
  private val calculationSourceDataService: CalculationSourceDataService,
  private val calculationReasonRepository: CalculationReasonRepository,
  private val calculationTransactionalService: CalculationTransactionalService,
  private val comparisonRepository: ComparisonRepository,
  private val comparisonPersonRepository: ComparisonPersonRepository,
  private val objectMapper: ObjectMapper,
  private val ersedEligibilityService: ErsedEligibilityService,
  private val validationService: ValidationService,
  private val bookingService: BookingService,
  private val featureToggles: FeatureToggles,
  private val calculationRequestRepository: CalculationRequestRepository,
  private val legacySentenceCalculationRepository: LegacySentenceCalculationRepository,
) {

  private val bulkCalculationReason: CalculationReason by lazy {
    calculationReasonRepository.findTopByIsBulkTrue().orElseThrow {
      EntityNotFoundException("The bulk calculation reason was not found.")
    }
  }

  @Transactional
  fun handleBulkComparisonMessage(message: InternalMessage<BulkComparisonMessageBody>) {
    val personId = message.body.personId
    val comparison = comparisonRepository.findById(message.body.comparisonId).getOrElse {
      log.error("Couldn't handle message for comparison ${message.body.comparisonId}")
      return
    }
    val establishment = message.body.establishment

    calculateAndStoreResult(personId, comparison, establishment, message.body.username)
  }

  @Transactional
  fun updateCountsAndCheckIfComparisonIsComplete(message: InternalMessage<BulkComparisonMessageBody>) {
    val comparison = comparisonRepository.findById(message.body.comparisonId).getOrElse {
      log.error("Couldn't handle message for comparison ${message.body.comparisonId}")
      return
    }
    if (comparison.comparisonStatus == ComparisonStatus.PROCESSING) {
      val count = comparisonPersonRepository.countByComparisonId(comparisonId = comparison.id())
      comparison.numberOfPeopleCompared = count
      if (comparison.numberOfPeopleCompared >= comparison.numberOfPeopleExpected) {
        val failedCount = comparisonPersonRepository.countFailures(comparisonId = comparison.id())
        comparison.numberOfPeopleComparisonFailedFor = failedCount
        comparison.comparisonStatus = ComparisonStatus.COMPLETED
        comparisonRepository.save(comparison)
      }
    }
  }

  private fun calculateAndStoreResult(
    personId: String,
    comparison: Comparison,
    establishment: String?,
    username: String,
  ) {
    val existingPerson = comparisonPersonRepository.findByComparisonIdAndPerson(comparison.id(), personId)
    if (existingPerson.isNotEmpty()) {
      // Already processed and this is a retry from timeout.
      return
    }
    val prisonerDetails = try {
      prisonService.getOffenderDetail(personId)
    } catch (e: WebClientResponseException) {
      if (HttpStatus.NOT_FOUND.isSameCodeAs(e.statusCode)) {
        saveComparisonPersonWithFatalError(
          comparison,
          personId,
          null,
          "",
          e,
          null,
        )
        return
      } else {
        throw e
      }
    }

    val establishmentValue = getEstablishmentValueForComparisonPerson(comparison, establishment)

    val sourceData = try {
      calculationSourceDataService.getCalculationSourceData(prisonerDetails, SourceDataLookupOptions.default())
    } catch (e: Exception) {
      saveComparisonPersonWithFatalError(
        comparison,
        personId,
        null,
        establishmentValue,
        e,
        null,
      )
      return
    }

    val previouslyCalculatedDates = if (featureToggles.useCrdsAsSourceOfDates) {
      calculationRequestRepository.findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(sourceData.prisonerDetails.bookingId(), CalculationStatus.CONFIRMED.name).getOrNull()?.let { calculationRequest ->
        val finalDates = calculationRequest.calculationOutcomes.toBulkComparisonMap()
        when (calculationRequest.calculationType) {
          CalculationType.ENTERED_IN_NOMIS -> {
            val legacySentenceCalculation = legacySentenceCalculationRepository.findByCalculationRequestId(calculationRequest.id()) ?: throw IllegalStateException("Imported calculation (${calculationRequest.id()} without legacy sentence calculation")
            legacySentenceCalculation.toComparableCalculatedDates()
          }
          CalculationType.GENUINE_OVERRIDE -> {
            val overriddenCalculationRequest = calculationRequestRepository.findById(calculationRequest.overridesCalculationRequestId!!).getOrElse { throw IllegalStateException("Override (${calculationRequest.id()} without overridden calculation") }
            val finalDates = calculationRequest.calculationOutcomes.toBulkComparisonMap()
            ComparableCalculatedDates(
              finalDates,
              overriddenCalculationRequest.calculationOutcomes.toBulkComparisonMap(),
              finalDates,
            )
          }
          else -> ComparableCalculatedDates(finalDates, finalDates, finalDates)
        }
      }
    } else {
      sourceData.prisonerDetails.sentenceDetail?.let { sentenceCalcDates ->
        ComparableCalculatedDates(sentenceCalcDates.toComparableCalculatedMap(), sentenceCalcDates.toCalculatedMap(), sentenceCalcDates.toOverrideMap())
      }
    }

    val calculationUserInput = CalculationUserInputs(
      listOf(),
      hasExistingErsed(previouslyCalculatedDates) && isEligibleForErsed(sourceData),
    )

    val validationResult = try {
      val messages =
        validationService.validate(sourceData, calculationUserInput, ValidationOrder.allValidations()).map { it ->
          if (it.code == ValidationCode.CONCURRENT_CONSECUTIVE_SENTENCES_DURATION) {
            ValidationMessage(ValidationCode.CONCURRENT_CONSECUTIVE_SENTENCES_NOTIFICATION)
          } else {
            it
          }
        }
      if (messages.isNotEmpty()) {
        ValidationResult(messages, null, null, null)
      } else {
        val booking = bookingService.getBooking(sourceData)
        val calculatedReleaseDates = calculationTransactionalService.calculate(
          booking,
          CalculationStatus.BULK,
          sourceData,
          bulkCalculationReason,
          calculationUserInput,
          historicalTusedSource = sourceData.historicalTusedData?.historicalTusedSource,
          usernameOverride = username,
        )
        ValidationResult(
          messages,
          booking,
          calculatedReleaseDates,
          calculatedReleaseDates.calculationOutput?.calculationResult,
        )
      }
    } catch (e: Exception) {
      saveComparisonPersonWithFatalError(
        comparison,
        personId,
        sourceData,
        establishmentValue,
        e,
        previouslyCalculatedDates,
      )
      return
    }

    val sdsPlusSentenceAndOffences = sourceData.sentenceAndOffences.filter { it.sdsReleaseArrangements?.isSDSPlus == true }

    val mismatchType = determineMismatchType(validationResult, previouslyCalculatedDates)

    val mismatch = Mismatch(
      isMatch = mismatchType == MismatchType.NONE,
      isValid = validationResult.messages.isEmpty(),
      calculatedReleaseDates = validationResult.calculatedReleaseDates,
      calculationResult = validationResult.calculationResult,
      type = mismatchType,
      messages = validationResult.messages,
    )

    comparisonPersonRepository.save(
      ComparisonPerson(
        comparisonId = comparison.id(),
        person = personId,
        lastName = WordUtils.capitalizeFully(sourceData.prisonerDetails.lastName),
        latestBookingId = sourceData.prisonerDetails.bookingId(),
        isMatch = mismatch.isMatch,
        isValid = mismatch.isValid,
        isFatal = false,
        mismatchType = mismatch.type,
        validationMessages = objectMapper.valueToTree(mismatch.messages),
        calculatedByUsername = comparison.calculatedByUsername,
        calculationRequestId = mismatch.calculatedReleaseDates?.calculationRequestId,
        nomisDates = previouslyCalculatedDates?.let { objectMapper.valueToTree(it.calculatedDates) }
          ?: objectMapper.createObjectNode(),
        overrideDates = previouslyCalculatedDates?.let { objectMapper.valueToTree(it.overrideDates) }
          ?: objectMapper.createObjectNode(),
        breakdownByReleaseDateType = mismatch.calculationResult?.let { objectMapper.valueToTree(it.breakdownByReleaseDateType) }
          ?: objectMapper.createObjectNode(),
        isActiveSexOffender = validationResult.booking?.offender?.isActiveSexOffender ?: false,
        sdsPlusSentencesIdentified = objectMapper.valueToTree(sdsPlusSentenceAndOffences),
        establishment = establishmentValue,
        hasIndeterminateSentences = sourceData.sentenceAndOffences.any { SentenceCalculationType.isIndeterminate(it.sentenceCalculationType) },
      ),
    )
  }

  private fun hasExistingErsed(previouslyCalculatedDates: ComparableCalculatedDates?): Boolean = previouslyCalculatedDates?.datesForComparison[ReleaseDateType.ERSED] != null

  private fun isEligibleForErsed(sourceData: CalculationSourceData): Boolean = ersedEligibilityService.sentenceIsEligible(sourceData.prisonerDetails.bookingId()).isValid

  private fun saveComparisonPersonWithFatalError(
    comparison: Comparison,
    personId: String,
    sourceData: CalculationSourceData?,
    establishment: String?,
    lastException: Throwable,
    previouslyCalculatedDates: ComparableCalculatedDates?,
  ) {
    val trimmedException = lastException.message?.trim()?.take(256) ?: "Exception had no message"
    log.error(
      "Failed to create comparison for $personId due to \"$trimmedException\"",
      lastException,
    )
    comparisonPersonRepository.save(
      ComparisonPerson(
        comparisonId = comparison.id(),
        person = personId,
        lastName = WordUtils.capitalizeFully(sourceData?.prisonerDetails?.lastName),
        latestBookingId = sourceData?.prisonerDetails?.bookingId ?: -1L,
        isMatch = false,
        isValid = false,
        isFatal = true,
        mismatchType = MismatchType.FATAL_EXCEPTION,
        validationMessages = objectMapper.valueToTree(emptyList<ValidationMessage>()),
        calculatedByUsername = comparison.calculatedByUsername,
        nomisDates = previouslyCalculatedDates?.let { objectMapper.valueToTree(previouslyCalculatedDates.calculatedDates) }
          ?: objectMapper.createObjectNode(),
        overrideDates = previouslyCalculatedDates?.let { objectMapper.valueToTree(it.overrideDates) }
          ?: objectMapper.createObjectNode(),
        breakdownByReleaseDateType = objectMapper.createObjectNode(),
        isActiveSexOffender = sourceData?.prisonerDetails?.isActiveSexOffender(),
        sdsPlusSentencesIdentified = objectMapper.createObjectNode(),
        establishment = establishment,
        fatalException = trimmedException,
        hasIndeterminateSentences = sourceData?.sentenceAndOffences?.any { SentenceCalculationType.isIndeterminate(it.sentenceCalculationType) },
      ),
    )
  }

  private fun determineMismatchType(
    validationResult: ValidationResult,
    sentenceCalcDates: ComparableCalculatedDates?,
  ): MismatchType {
    if (validationResult.messages.isEmpty()) {
      val datesMatch =
        doDatesMatch(validationResult.calculatedReleaseDates, sentenceCalcDates)
      return if (datesMatch) MismatchType.NONE else MismatchType.RELEASE_DATES_MISMATCH
    }

    val unsupportedSentenceType =
      validationResult.messages.any { it.type.isUnsupported() }
    if (unsupportedSentenceType) {
      return MismatchType.UNSUPPORTED_SENTENCE_TYPE
    }

    return MismatchType.VALIDATION_ERROR
  }

  private fun doDatesMatch(
    calculatedReleaseDates: CalculatedReleaseDates?,
    previouslyCalculatedDates: ComparableCalculatedDates?,
  ): Boolean {
    if (calculatedReleaseDates != null && calculatedReleaseDates.dates.isNotEmpty()) {
      val calculatedSentenceCalcDates = calculatedReleaseDates.toSentenceCalcDates().let {
        ComparableCalculatedDates(it.toComparableCalculatedMap(), it.toCalculatedMap(), it.toOverrideMap())
      }
      if (previouslyCalculatedDates != null) {
        return calculatedSentenceCalcDates.datesForComparison.filter { it.key in TYPES_TO_COMPARE } == previouslyCalculatedDates.datesForComparison.filter { it.key in TYPES_TO_COMPARE }
      }
    }
    return true
  }

  fun getEstablishmentValueForComparisonPerson(comparison: Comparison, establishment: String?): String? {
    val establishmentValue = if (comparison.comparisonType != ComparisonType.MANUAL) {
      if (establishment == null || establishment == "") {
        comparison.prison!!
      } else {
        establishment
      }
    } else {
      null
    }
    return establishmentValue
  }

  companion object {
    val log: Logger = LoggerFactory.getLogger(this::class.java)

    private fun List<CalculationOutcome>.toBulkComparisonMap(): Map<ReleaseDateType, LocalDate?> = mapOf(
      ReleaseDateType.SED to (this.find { it.calculationDateType == ReleaseDateType.SLED.name }?.outcomeDate ?: this.find { it.calculationDateType == ReleaseDateType.SED.name }?.outcomeDate),
      ReleaseDateType.ARD to this.find { it.calculationDateType == ReleaseDateType.ARD.name }?.outcomeDate,
      ReleaseDateType.CRD to this.find { it.calculationDateType == ReleaseDateType.CRD.name }?.outcomeDate,
      ReleaseDateType.NPD to this.find { it.calculationDateType == ReleaseDateType.NPD.name }?.outcomeDate,
      ReleaseDateType.PRRD to this.find { it.calculationDateType == ReleaseDateType.PRRD.name }?.outcomeDate,
      ReleaseDateType.LED to (this.find { it.calculationDateType == ReleaseDateType.SLED.name }?.outcomeDate ?: this.find { it.calculationDateType == ReleaseDateType.LED.name }?.outcomeDate),
      ReleaseDateType.HDCED to this.find { it.calculationDateType == ReleaseDateType.HDCED.name }?.outcomeDate,
      ReleaseDateType.PED to this.find { it.calculationDateType == ReleaseDateType.PED.name }?.outcomeDate,
      ReleaseDateType.ETD to this.find { it.calculationDateType == ReleaseDateType.ETD.name }?.outcomeDate,
      ReleaseDateType.MTD to this.find { it.calculationDateType == ReleaseDateType.MTD.name }?.outcomeDate,
      ReleaseDateType.LTD to this.find { it.calculationDateType == ReleaseDateType.LTD.name }?.outcomeDate,
      ReleaseDateType.TUSED to this.find { it.calculationDateType == ReleaseDateType.TUSED.name }?.outcomeDate,
      ReleaseDateType.DPRRD to this.find { it.calculationDateType == ReleaseDateType.DPRRD.name }?.outcomeDate,
      ReleaseDateType.ERSED to this.find { it.calculationDateType == ReleaseDateType.ERSED.name }?.outcomeDate,
    )

    private fun LegacySentenceCalculation.toComparableCalculatedDates(): ComparableCalculatedDates = ComparableCalculatedDates(
      this.toComparableCalculatedMap(),
      this.toCalculatedMap(),
      this.toOverrideMap(),
    )
    private val TYPES_TO_COMPARE = setOf(
      ReleaseDateType.SED,
      ReleaseDateType.ARD,
      ReleaseDateType.CRD,
      ReleaseDateType.NPD,
      ReleaseDateType.PRRD,
      ReleaseDateType.LED,
      ReleaseDateType.HDCED,
      ReleaseDateType.PED,
      ReleaseDateType.ETD,
      ReleaseDateType.MTD,
      ReleaseDateType.LTD,
      ReleaseDateType.DPRRD,
      ReleaseDateType.ERSED,
    )
  }

  private data class ComparableCalculatedDates(val datesForComparison: Map<ReleaseDateType, LocalDate?>, val calculatedDates: Map<ReleaseDateType, LocalDate?>, val overrideDates: Map<ReleaseDateType, LocalDate?>)
}
