package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository

import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.EntityGraph.EntityGraphType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.CalculationRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CalculationStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerModifiedReason
import java.time.LocalDateTime
import java.util.Optional
import java.util.UUID

@Repository
interface CalculationRequestRepository : JpaRepository<CalculationRequest, Long> {

  @EntityGraph(value = "CalculationRequest.detail", type = EntityGraphType.LOAD)
  fun findFirstByPrisonerIdAndBookingIdAndCalculationStatusOrderByCalculatedAtDesc(
    prisonerId: String,
    bookingId: Long,
    calculationStatus: String,
  ): Optional<CalculationRequest>

  @EntityGraph(value = "CalculationRequest.detail", type = EntityGraphType.LOAD)
  fun findByIdAndCalculationStatus(calculationRequestId: Long, calculationStatus: String): Optional<CalculationRequest>

  @EntityGraph(value = "CalculationRequest.detail", type = EntityGraphType.LOAD)
  fun findByCalculationReference(calculationReference: UUID): Optional<CalculationRequest>

  @EntityGraph(value = "CalculationRequest.detail", type = EntityGraphType.LOAD)
  fun findAllByPrisonerIdAndCalculationStatus(prisonerId: String, calculationStatus: String): List<CalculationRequest>

  @EntityGraph(value = "CalculationRequest.detail", type = EntityGraphType.LOAD)
  fun findFirstByBookingIdAndCalculationStatusOrderByCalculatedAtDesc(bookingId: Long, status: String = CalculationStatus.CONFIRMED.name): Optional<CalculationRequest>

  @EntityGraph(value = "CalculationRequest.detail", type = EntityGraphType.LOAD)
  fun findFirstByPrisonerIdAndCalculationStatusOrderByCalculatedAtDesc(prisonerId: String, status: String = CalculationStatus.CONFIRMED.name): Optional<CalculationRequest>

  @Query(
    """
        SELECT cr
        FROM CalculationRequest cr
        JOIN FETCH cr.calculationOutcomes
        WHERE cr.prisonerId = :prisonerId
          AND cr.calculationStatus = :calculationStatus
          AND cr.manualCalculationReason IS NOT EMPTY
          AND cr.calculationOutcomes IS NOT EMPTY
        ORDER BY cr.id DESC
        FETCH FIRST 1 ROWS ONLY
        """,
  )
  fun findLatestManualCalculation(
    prisonerId: String,
    calculationStatus: String,
  ): CalculationRequest?

  @Query(
    """
        SELECT cr
        FROM CalculationRequest cr
        JOIN FETCH cr.approvedDatesSubmissions
        WHERE cr.prisonerId = :prisonerId
          AND cr.calculationStatus = 'CONFIRMED'
          AND cr.approvedDatesSubmissions IS NOT EMPTY
        ORDER BY cr.calculatedAt DESC
        FETCH FIRST 1 ROWS ONLY
        """,
  )
  fun findLatestCalculationWithApprovedDates(prisonerId: String): CalculationRequest?

  @Query(
    """
        SELECT cr
        FROM CalculationRequest cr
        JOIN FETCH cr.calculationOutcomes
        WHERE cr.prisonerId = :prisonerId
          AND cr.calculationStatus = 'CONFIRMED'
          AND cr.reasonForCalculation.eligibleForPreviouslyRecordedSled = true
        ORDER BY cr.calculatedAt DESC
        FETCH FIRST 1 ROWS ONLY
        """,
  )
  fun findLatestCalculationForPreviousSLED(prisonerId: String): CalculationRequest?

  @Query(
    """
        SELECT cr.id
        FROM CalculationRequest cr
        WHERE  cr.calculationStatus = 'PRELIMINARY'
        AND cr.calculatedAt < :minAge
        ORDER BY cr.calculatedAt
        LIMIT :limit
        """,
  )
  fun findPreliminaryCalculationRequestIdsOlderThan(
    @Param("minAge") minAge: LocalDateTime,
    @Param("limit") limit: Int,
  ): List<Long>

  @Query("DELETE FROM CalculationRequest WHERE id = :calculationRequestId")
  @Modifying
  fun deleteByCalculationRequestId(calculationRequestId: Long)

  @Query("DELETE FROM CalculationRequestUserInput WHERE calculationRequest.id = :calculationRequestId")
  @Modifying
  fun deleteUserInput(calculationRequestId: Long)

  @Query("DELETE FROM CalculationRequestSentenceUserInput WHERE calculationRequestUserInput.calculationRequest.id = :calculationRequestId")
  @Modifying
  fun deleteSentenceUserInput(calculationRequestId: Long)

  @Query("UPDATE CalculationRequest SET prisonerId = :toPrisoner, prisonerModifiedReason = :reason, prisonerModifiedPreviousPrisonerId = :fromPrisoner, prisonerModifiedAt = :timestamp WHERE bookingId = :bookingId and prisonerId = :fromPrisoner")
  @Modifying
  fun moveBooking(bookingId: Long, fromPrisoner: String, toPrisoner: String, reason: PrisonerModifiedReason, timestamp: LocalDateTime = LocalDateTime.now())

  @Query("UPDATE CalculationRequest SET prisonerId = :toPrisoner, prisonerModifiedReason = :reason, prisonerModifiedPreviousPrisonerId = :fromPrisoner, prisonerModifiedAt = :timestamp WHERE prisonerId = :fromPrisoner")
  @Modifying
  fun mergePrisoners(fromPrisoner: String, toPrisoner: String, reason: PrisonerModifiedReason, timestamp: LocalDateTime = LocalDateTime.now())

  // this sets the status back to confirmed as it might have been orphaned by a migration of the previous prisoner
  @Query("UPDATE CalculationRequest SET prisonerId = :toPrisoner, prisonerModifiedReason = :reason, prisonerModifiedPreviousPrisonerId = :fromPrisoner, prisonerModifiedAt = :timestamp, calculationStatus = 'CONFIRMED' WHERE id = :calculationRequestId")
  @Modifying
  fun moveConfirmedCalculationRequestToPrisoner(calculationRequestId: Long, fromPrisoner: String, toPrisoner: String, reason: PrisonerModifiedReason, timestamp: LocalDateTime = LocalDateTime.now())

  @Query(
    """
    UPDATE calculation_request cr
    SET calculation_status = 'ORPHANED' 
    WHERE cr.prisoner_id = :prisonerId
    AND cr.calculation_status = 'CONFIRMED'
    AND NOT EXISTS (SELECT calculation_request_id FROM legacy_sentence_calculations lsc WHERE lsc.prisoner_id = :prisonerId AND lsc.calculation_request_id = cr.id)
    """,
    nativeQuery = true,
  )
  @Modifying
  fun hideOrphanedConfirmedCalculationRequests(prisonerId: String)
}
