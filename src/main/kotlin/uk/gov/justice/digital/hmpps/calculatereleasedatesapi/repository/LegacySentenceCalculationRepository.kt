package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.repository

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.LegacySentenceCalculation

@Repository
interface LegacySentenceCalculationRepository : JpaRepository<LegacySentenceCalculation, Long> {

  @Modifying
  @Query("DELETE FROM LegacySentenceCalculation WHERE prisonerId = :prisonerId")
  fun deleteAllByPrisonerId(prisonerId: String)

  @Query("SELECT c FROM LegacySentenceCalculation c WHERE c.prisonerId = :prisonerId")
  fun getByPrisonerId(prisonerId: String): List<LegacySentenceCalculation>

  @Query("UPDATE LegacySentenceCalculation SET prisonerId = :toPrisoner WHERE prisonerId = :fromPrisoner")
  @Modifying
  fun mergePrisoners(fromPrisoner: String, toPrisoner: String)

  @Query("UPDATE LegacySentenceCalculation SET prisonerId = :toPrisoner WHERE bookingId = :bookingId and prisonerId = :fromPrisoner")
  @Modifying
  fun moveBooking(bookingId: Long, fromPrisoner: String, toPrisoner: String)

  fun findFirstByBookingIdOrderByCalculationDateDesc(bookingId: Long): LegacySentenceCalculation?

  @Query(
    """
        SELECT calculation
        FROM LegacySentenceCalculation calculation
        WHERE calculation.bookingId IN :bookingIds
          AND calculation.calculationDate = (
            SELECT MAX(latest.calculationDate)
            FROM LegacySentenceCalculation latest
            WHERE latest.bookingId = calculation.bookingId
          )
    """,
  )
  fun findLatestByBookingIdIn(bookingIds: Collection<Long>): List<LegacySentenceCalculation>

  fun findFirstByPrisonerIdOrderByCalculationDateDesc(prisonerId: String): LegacySentenceCalculation?

  fun findByPrisonerIdAndBookingIdOrderByCalculationDateDesc(prisonerId: String, bookingId: Long): List<LegacySentenceCalculation>

  fun findByCalculationRequestId(calculationRequestId: Long): LegacySentenceCalculation?
}
