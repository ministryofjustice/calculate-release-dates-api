package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation

import org.springframework.stereotype.Service
import org.threeten.extra.LocalDateRange
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.SentenceAndOffence
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Service
class ValidationUtilities {
  fun sortByCaseNumberAndLineSequence(a: SentenceAndOffence, b: SentenceAndOffence): Int {
    if (a.caseSequence > b.caseSequence) return 1
    if (a.caseSequence < b.caseSequence) return -1
    return a.lineSequence - b.lineSequence
  }
  internal fun getCaseSeqAndLineSeq(sentencesAndOffence: SentenceAndOffence) = listOf(sentencesAndOffence.caseSequence.toString(), sentencesAndOffence.lineSequence.toString())

  fun buildOverlappingMessageArguments(range1: LocalDateRange, range2: LocalDateRange): List<String> = listOf(
    formatDate(range1.start),
    formatDate(range1.end),
    formatDate(range2.start),
    formatDate(range2.end),
  )

  internal fun getCourtCaseArguments(sentencesAndOffence: SentenceAndOffence) = listOf(
    formatDate(sentencesAndOffence.sentenceDate),
    sentencesAndOffence.caseReference?.let { " $it" } ?: "",
    sentencesAndOffence.courtDescription?.let { " at $it" } ?: "",
    sentencesAndOffence.offence.offenceCode,
    sentencesAndOffence.offence.offenceDescription,
  )

  private fun formatDate(date: LocalDate): String = date.format(DATE_FORMAT)

  companion object {
    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
  }
}
