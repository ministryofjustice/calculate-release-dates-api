package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service

import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.left
import arrow.core.right
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.core.codec.DecodingException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.client.AgencyRegisterApiClient
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.exceptions.CrdWebException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.exceptions.NoValidReturnToCustodyDateException
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.Agency
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NomisCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NormalisedSentenceAndOffence
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceAndOffenceWithReleaseArrangements
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceCalculationSummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.FixedTermRecallDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.ReturnToCustodyDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.UpdateOffenderDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.BookingAndSentenceAdjustments
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.PrisonApiExternalMovement
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.PrisonerInPrisonSummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.prisonapi.model.CalculablePrisoner
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacyCalculationReasonRepository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository.LegacySentenceCalculationRepository
import java.time.LocalDate
import kotlin.jvm.optionals.getOrNull

@Service
class PrisonService(
  private val prisonApiClient: PrisonApiClient,
  private val releaseArrangementLookupService: ReleaseArrangementLookupService,
  private val legacyCalculationReasonRepository: LegacyCalculationReasonRepository,
  private val legacySentenceCalculationRepository: LegacySentenceCalculationRepository,
  private val agencyRegisterApiClient: AgencyRegisterApiClient,
  private val featureToggles: FeatureToggles,
) {

  fun getExternalMovements(
    sentenceAndOffences: List<SentenceAndOffenceWithReleaseArrangements>,
    prisonerId: String,
  ): List<PrisonApiExternalMovement> {
    val earliestSentenceDate = sentenceAndOffences.minOfOrNull { it.sentenceDate }
    if (earliestSentenceDate != null) {
      return prisonApiClient.getExternalMovements(prisonerId, earliestSentenceDate)
    }
    return emptyList()
  }

  fun getFixedTermRecallDetails(
    bookingId: Long,
    bookingHasFixedTermRecall: Boolean,
  ): Pair<FixedTermRecallDetails?, ReturnToCustodyDate?> {
    if (!bookingHasFixedTermRecall) return Pair(null, null)
    return try {
      prisonApiClient.getFixedTermRecallDetails(bookingId)
        ?.let { it to transform(it) }
        ?: (null to null)
    } catch (ex: DecodingException) {
      throw NoValidReturnToCustodyDateException("No valid Return To Custody Date found for bookingId $bookingId")
    }
  }

  fun getOffenderFinePayments(bookingId: Long) = prisonApiClient.getOffenderFinePayments(bookingId)

  fun getOffenderDetail(prisonerId: String): PrisonerDetails = prisonApiClient.getOffenderDetail(prisonerId)

  fun getLatestBookingIds(prisonerIds: List<String>) = prisonApiClient.getLatestBookingIds(prisonerIds)

  fun getBookingAndSentenceAdjustments(bookingId: Long, filterActive: Boolean = true): BookingAndSentenceAdjustments {
    val adjustments = prisonApiClient.getSentenceAndBookingAdjustments(bookingId)
    return BookingAndSentenceAdjustments(
      sentenceAdjustments = adjustments.sentenceAdjustments.filter { (!filterActive || it.active) && it.numberOfDays > 0 }.map { it.apply { it.bookingId = bookingId } },
      bookingAdjustments = adjustments.bookingAdjustments.filter { (!filterActive || it.active) && it.numberOfDays > 0 },
    )
  }

  fun getSentencesAndOffences(bookingId: Long, filterActive: Boolean = true): List<SentenceAndOffenceWithReleaseArrangements> {
    // There shouldn't be multiple offences associated to a single sentence; however there are at the moment (NOMIS doesn't
    // guard against it) therefore if there are multiple offences associated with one sentence then each offence is being
    // treated as a separate sentence
    val sentencesAndOffences = prisonApiClient.getSentencesAndOffences(bookingId)
      .flatMap { sentenceAndOffences -> sentenceAndOffences.offences.map { offence -> NormalisedSentenceAndOffence(sentenceAndOffences, offence) } }
      .filter { !filterActive || it.sentenceStatus == "A" }
    return releaseArrangementLookupService.populateReleaseArrangements(sentencesAndOffences)
  }

  fun getEarliestSentenceDate(bookingId: Long): LocalDate? = prisonApiClient.getSentencesAndOffences(bookingId)
    .filter { it.sentenceStatus == "A" }
    .minOfOrNull { it.sentenceDate }

  fun postReleaseDates(bookingId: Long, updateOffenderDates: UpdateOffenderDates) = prisonApiClient.postReleaseDates(bookingId, updateOffenderDates)

  fun getCurrentUserPrisonsList(): List<String> = prisonApiClient.getCurrentUserCaseLoads()
    ?.filter { it.caseLoadId != "KTI" }
    ?.map { caseLoad -> caseLoad.caseLoadId }
    ?: emptyList()

  fun getCalculablePrisonerByPrison(establishmentId: String): List<CalculablePrisoner> {
    var isLastPage = false
    var pageNumber = 0
    val calculableSentenceEnvelope = mutableListOf<CalculablePrisoner>()

    while (!isLastPage) {
      val calculableSentenceEnvelopePage =
        prisonApiClient.getCalculablePrisonerByPrison(establishmentId, pageNumber)
      calculableSentenceEnvelope.addAll(calculableSentenceEnvelopePage.content)
      isLastPage = calculableSentenceEnvelopePage.isLast
      pageNumber++
    }
    return calculableSentenceEnvelope
  }

  fun getCalculationsForAPrisonerId(prisonerId: String): List<SentenceCalculationSummary> {
    if (featureToggles.useCrdsAsSourceOfDates) {
      // limited to current booking as Prison API does that behind the scenes
      val bookingId = getOffenderDetail(prisonerId).bookingId()
      return legacySentenceCalculationRepository.findByPrisonerIdAndBookingIdOrderByCalculationDateDesc(prisonerId, bookingId)
        .map { it.toSentenceCalculationSummary() }
    }
    return prisonApiClient.getCalculationsForAPrisonerId(prisonerId)
  }

  fun getPrisonNames(): List<Agency> {
    if (featureToggles.useAgencyRegisterForPrisonNames) {
      return agencyRegisterApiClient.getActivePrisons().map { (val prisonId, val prisonName) ->
        Agency(
          agencyId = prisonId,
          description = prisonName,
        )
      }
    }
    return prisonApiClient.getAgenciesByType("INST")
  }

  @Transactional(readOnly = true)
  fun getOffenderKeyDates(bookingId: Long): Either<String, OffenderKeyDates> {
    if (featureToggles.useCrdsAsSourceOfDates) {
      val latestByBookingId = legacySentenceCalculationRepository.findFirstByBookingIdOrderByCalculationDateDesc(bookingId)
      return latestByBookingId?.toOffenderKeyDates()?.right() ?: "Booking ($bookingId) not found or has no calculations".left()
    }
    return prisonApiClient.getOffenderKeyDates(bookingId)
  }

  @Transactional(readOnly = true)
  fun getLatestOffenderKeyDates(bookingIds: Collection<Long>): Map<Long, OffenderKeyDates?> {
    if (featureToggles.useCrdsAsSourceOfDates) {
      val latestByBookingId = legacySentenceCalculationRepository.findLatestByBookingIdIn(bookingIds).associate { it.bookingId to it.toOffenderKeyDates() }
      return bookingIds.associateWith { latestByBookingId[it] }
    }

    // Not ideal to be making a prison-api call per bookingId, but this should be short-lived once we switch to useCrdsAsSourceOfDates
    return bookingIds.associate { bookingId ->
      bookingId to prisonApiClient.getOffenderKeyDates(bookingId).getOrElse { message ->
        if (message == "Booking ($bookingId) not found or has no calculations") return@associate bookingId to null
        throw CrdWebException(message, HttpStatus.INTERNAL_SERVER_ERROR)
      }
    }
  }

  @Transactional(readOnly = true)
  fun getNOMISOffenderKeyDates(offenderSentCalcId: Long): Either<String, OffenderKeyDates> {
    if (featureToggles.useCrdsAsSourceOfDates) {
      val legacySentenceCalculation = legacySentenceCalculationRepository.findById(offenderSentCalcId).getOrNull()
      return legacySentenceCalculation?.toOffenderKeyDates()?.right() ?: "Offender Key Dates for offenderSentCalcId ($offenderSentCalcId) not found".left()
    }
    return prisonApiClient.getNOMISOffenderKeyDates(offenderSentCalcId)
  }

  @Transactional(readOnly = true)
  fun getNOMISCalcReasons(): List<NomisCalculationReason> {
    if (featureToggles.useCrdsAsSourceOfDates) {
      return legacyCalculationReasonRepository.findAll().map { NomisCalculationReason(it.code, it.description) }
    }
    return prisonApiClient.getNOMISCalcReasons()
  }

  fun getPrisonerInPrisonSummary(prisonerId: String): PrisonerInPrisonSummary = prisonApiClient.getPrisonerInPrisonSummary(prisonerId)

  companion object {
    val log: Logger = LoggerFactory.getLogger(this::class.java)
  }
}
