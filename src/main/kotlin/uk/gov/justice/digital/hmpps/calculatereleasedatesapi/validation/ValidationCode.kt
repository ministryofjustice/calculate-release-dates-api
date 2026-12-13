package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation

import io.swagger.v3.oas.annotations.media.Schema
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.CONCURRENT_CONSECUTIVE
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.INCORRECT_OFFENCE
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.MANUAL_ENTRY_JOURNEY_REQUIRED
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.SUSPENDED_OFFENCE
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.UNSUPPORTED_CALCULATION
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.UNSUPPORTED_SENTENCE
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationType.VALIDATION

@Schema(description = "Validation code details")
enum class ValidationCode(val message: String, val validationType: ValidationType = VALIDATION, val contentType: ValidationMessageContentType = ValidationMessageContentType.PLAIN_TEXT, val validationFixSource: ValidationFixSource? = null) {
  ADJUSTMENT_AFTER_RELEASE_ADA("The from date for Additional days awarded (ADA) should be the date of the adjudication hearing.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUDICATIONS),
  ADJUSTMENT_AFTER_RELEASE_RADA("The from date for Restored additional days awarded (RADA) must be the date the additional days were remitted.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUDICATIONS),
  ADJUSTMENT_FUTURE_DATED_ADA("The from date for Additional days awarded (ADA) should be the date of the adjudication hearing.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUDICATIONS),
  ADJUSTMENT_FUTURE_DATED_RADA("The from date for Restored additional days awarded (RADA) must be the date the additional days were remitted.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUDICATIONS),
  ADJUSTMENT_FUTURE_DATED_UAL("The from date for Unlawfully at Large (UAL) must be the first day the prisoner was deemed UAL.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),
  ADJUSTMENT_INVALID_DATE_RANGE($$"The %1$s 'from' date is after the %1$s 'to' date.<br/>Update these details in the <a href=\"%2$s/%3$s\">Adjustments service</a>.", ValidationType.VALIDATION_FIXABLE_IN_DPS, ValidationMessageContentType.HTML),
  A_FINE_SENTENCE_CONSECUTIVE("A sentence is consecutive to a default term.", UNSUPPORTED_CALCULATION),
  A_FINE_SENTENCE_CONSECUTIVE_TO(
    "A default term is consecutive to another default term or sentence.",
    UNSUPPORTED_CALCULATION,
  ),
  DTO_RECALL("A DTO SEC104 or SEC105 has a breach term.", UNSUPPORTED_CALCULATION), // can still be used when parsing historic comparisons
  A_FINE_SENTENCE_MISSING_FINE_AMOUNT($$"Sentence starting on %1$s in Court case%2$s%3$s for offence %4$s must include a fine amount", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  A_FINE_SENTENCE_WITH_PAYMENTS("Any of the fine amount for a default term has been paid.", UNSUPPORTED_CALCULATION),
  CUSTODIAL_PERIOD_EXTINGUISHED_REMAND("The amount of remand exceeds the custodial period.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),
  CUSTODIAL_PERIOD_EXTINGUISHED_TAGGED_BAIL("The amount of remand and tagged bail exceeds the custodial period.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),

  // replaces CUSTODIAL_PERIOD_EXTINGUISHED_REMAND and CUSTODIAL_PERIOD_EXTINGUISHED_TAGGED_BAIL which are maintained for historic bulk calcs
  RELEASE_DATE_BEFORE_SENTENCE_DATE("The amount of %s exceeds the custodial period. Update the unused deductions in the <a href=\"%s/%s/manual-unused-deductions/days/edit\">Adjustments service</a>.", ValidationType.VALIDATION_FIXABLE_IN_DPS, ValidationMessageContentType.HTML),
  DUPLICATE_OR_OVERLAPPING_UAL("UAL time can only be added once, it can cannot overlap with other UAL dates. Update UAL in the <a href=\"%s/%s/unlawfully-at-large/view\">Adjustments service</a>.", ValidationType.VALIDATION_FIXABLE_IN_DPS, ValidationMessageContentType.HTML),
  ADJUSTMENT_LINKED_TO_INACTIVE_SENTENCE("An adjustment has been linked to an inactive sentence. You must remove any adjustments that are no longer relevant to this case. <a href=\"%s/%s\">Review the adjustments</a>.", ValidationType.VALIDATION_FIXABLE_IN_DPS, ValidationMessageContentType.HTML),
  PROGRESSION_MODEL_UNSUPPORTED_EXTINGUISHED_SENTENCE("Remand and/or tagged bail exceeds Progression Model custodial period.", MANUAL_ENTRY_JOURNEY_REQUIRED),
  DTO_CONSECUTIVE_TO_SENTENCE("A DTO is consecutive to a sentence type that is not a DTO", UNSUPPORTED_CALCULATION),
  DTO_HAS_SENTENCE_CONSECUTIVE_TO_IT("A non-DTO sentence is consecutive to a DTO.", UNSUPPORTED_CALCULATION),
  EDS18_EDS21_EDSU18_SENTENCE_TYPE_INCORRECT($$"The sentence type for Court case%2$s%3$s for offence %4$s %5$s is invalid for the sentence date %1$s entered.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  EDS_LICENCE_TERM_LESS_THAN_ONE_YEAR("Court case %s NOMIS line reference %s must have a licence term of at least one year."),
  EDS_LICENCE_TERM_MORE_THAN_EIGHT_YEARS("Court case %s NOMIS line reference %s must have a licence term that does not exceed 8 years."),
  FTR_SENTENCES_CONFLICT_WITH_EACH_OTHER("The fixed term recalls in this calculation must all be the same, either 14, 28 or 56 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_14_DAYS_BUT_LENGTH_IS_28("You cannot have 28 days recall for a 14 day fixed term recall sentence type.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_28_DAYS_BUT_LENGTH_IS_14("You cannot have 14 days recall for a 28 day fixed term recall sentence type.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_14_DAYS_SENTENCE_GE_12_MONTHS("The sentence length is 12 months or more, so the fixed term recall should be 28 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_14_DAYS_AGGREGATE_GE_12_MONTHS("The aggregate sentence length for the consecutive sentences is 12 months or more, so the fixed term recall should be 28 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_28_DAYS_SENTENCE_LT_12_MONTHS("The sentence is less than 12 months so the fixed term recall should be 14 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_28_DAYS_AGGREGATE_LT_12_MONTHS("The aggregate sentence length for the consecutive sentences is less than 12 months, so the fixed term recall should be 14 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_14_DAYS_SENTENCE_GE_12_MONTHS("The sentence length is 12 months or more, so the fixed term sentence type should be 28 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_14_DAYS_AGGREGATE_GE_12_MONTHS("The aggregate sentence length for the consecutive sentences is 12 months or more, so the fixed term sentence type should be 28 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_14_DAYS_SENTENCE_GT_12_MONTHS("A 14-day fixed term recall has been selected. Based on the sentence information, this should be a 28-day fixed term recall.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_14_DAYS_SENTENCE_GAP_GT_14_DAYS("A 14-day fixed term recall has been selected. Based on the sentence information, this should be a 28-day fixed term recall.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_28_DAYS_SENTENCE_GAP_LT_14_DAYS("A 28-day fixed term recall has been selected. Based on the sentence information, this should be a 14-day fixed term recall.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_28_DAYS_SENTENCE_LT_12_MONTHS("The sentence length is less than 12 months, so the fixed term sentence type should be 14 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_28_DAYS_AGGREGATE_LT_12_MONTHS("The aggregate sentence length for the consecutive sentences is less than 12 months, so the fixed term sentence type should be 14 days.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_TYPE_48_DAYS_OVERLAPPING_SENTENCE("Unsupported FTR48 calculation", MANUAL_ENTRY_JOURNEY_REQUIRED),
  FTR_TYPE_56_UNSUPPORTED_RECALL("Fixed term recall while on %s", MANUAL_ENTRY_JOURNEY_REQUIRED),
  FTR_RTC_DATE_IN_FUTURE("Return to custody date must not be in the future.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_RTC_DATE_BEFORE_SENTENCE_DATE("Return to custody date cannot be before the sentence date.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  FTR_RTC_DATE_BEFORE_REVOCATION_DATE("Return to custody date must not be before the revocation date.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  LASPO_AR_SENTENCE_TYPE_INCORRECT($$"The sentence type for Court case%2$s%3$s for offence %4$s is invalid for the sentence date %1$s entered.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  MORE_THAN_ONE_IMPRISONMENT_TERM("Court case %s NOMIS line reference %s must only have one imprisonment term."),
  MORE_THAN_ONE_LICENCE_TERM("Court case %s NOMIS line reference %s must only have one licence term."),
  MULTIPLE_SENTENCES_CONSECUTIVE_TO("Court case %s NOMIS line reference %s has multiple sentences that have been made consecutive to it. A sentence should only have one other sentence consecutive to it."),
  OFFENCE_DATE_AFTER_SENTENCE_RANGE_DATE("The offence date range for court case %s NOMIS line reference %s must be before the sentence date."),
  OFFENCE_DATE_AFTER_SENTENCE_START_DATE("The offence date for court case %s NOMIS line reference %s must be before the sentence date."),
  OFFENCE_MISSING_DATE("Court case %s NOMIS line reference %s must include an offence date."),
  OFFENCE_DATE_OVER_OR_UNDER_100_YEARS_AGO("Court case %s NOMIS line reference %s offence date must be between %s and %s"),
  PRISONER_SUBJECT_TO_PTD("Prisoner has PTD alert after PCSC commencement date, this is unsupported", UNSUPPORTED_CALCULATION),
  REMAND_FROM_TO_DATES_REQUIRED("Remand periods must have a from and to date.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),
  REMAND_OVERLAPS_WITH_REMAND("Remand time can only be added once, it can cannot overlap with other remand dates.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),
  REMAND_OVERLAPS_WITH_SENTENCE("Remand time cannot be credited when a custodial sentence is being served.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),
  SEC236A_SENTENCE_TYPE_INCORRECT($$"The sentence type for Court case%2$s%3$s for offence %4$s is invalid for the sentence date %1$s entered.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  SEC_91_SENTENCE_TYPE_INCORRECT($$"The sentence type for Court case%2$s%3$s for offence %4$s is invalid for the sentence date %1$s entered.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  SENTENCE_HAS_MULTIPLE_TERMS($$"Court case%2$s%3$s for offence %4$s must only have one term.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  SENTENCE_HAS_NO_IMPRISONMENT_TERM($$"Court case%2$s%3$s for offence %4$s must include an imprisonment term.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  SENTENCE_HAS_NO_LICENCE_TERM($$"Court case%2$s%3$s for offence %4$s must include a licence term.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  SOPC18_SOPC21_SENTENCE_TYPE_INCORRECT($$"The sentence type entered for Court case%2$s%3$s for offence %4$s %5$s is invalid for the sentence date %1$s entered.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.COURT_CASES),
  SOPC_LICENCE_TERM_NOT_12_MONTHS("Court case %s NOMIS line reference %s must include a licence term of 12 months or 1 year."),
  SDS_TORERA_EXCLUSION("The calculation includes SDS TORERA offences.", UNSUPPORTED_CALCULATION),
  SOPC_TORERA_EXCLUSION("The calculation includes SOPC TORERA offences.", UNSUPPORTED_CALCULATION),
  UNSUPPORTED_ADJUSTMENT_LAWFULLY_AT_LARGE(
    "A Lawfully at large (LAL) adjustment has been recorded.",
    UNSUPPORTED_CALCULATION,
  ),
  UNSUPPORTED_ADJUSTMENT_SPECIAL_REMISSION(
    "There is a Special Remission (SR) adjustment on the associated booking",
    UNSUPPORTED_CALCULATION,
  ),
  UNSUPPORTED_ADJUSTMENT_TIME_SPENT_IN_CUSTODY_ABROAD(
    "A Time spent in custody abroad (TCA) adjustment has been recorded.",
    UNSUPPORTED_CALCULATION,
  ),
  UNSUPPORTED_ADJUSTMENT_TIME_SPENT_AS_AN_APPEAL_APPLICANT(
    "A Time spent as an appeal applicant (TSA) adjustment has been recorded.",
    UNSUPPORTED_CALCULATION,
  ),
  UNSUPPORTED_DTO_RECALL_SEC104_SEC105("A detention and training order has a SEC104 or SEC105 breach term.", UNSUPPORTED_CALCULATION),
  UNSUPPORTED_SENTENCE_TYPE("%s", UNSUPPORTED_SENTENCE),
  ZERO_IMPRISONMENT_TERM("Court case %s NOMIS line reference %s must include an imprisonment term greater than zero."),
  UNSUPPORTED_CALCULATION_DTO_WITH_RECALL("The calculation includes DTO and recalls.", UNSUPPORTED_CALCULATION),
  PRE_PCSC_DTO_WITH_ADJUSTMENT("If a Detention and training order (DTO) has a sentence date before 28 June 2022, %s cannot be applied."),
  BOTUS_CONSECUTIVE_TO_OTHER_SENTENCE("A BOTUS licence is consecutive with another sentence type.", UNSUPPORTED_CALCULATION),
  BOTUS_CONSECUTIVE_OR_CONCURRENT_TO_OTHER_SENTENCE("A BOTUS licence is concurrent/consecutive with another sentence type", UNSUPPORTED_CALCULATION),
  UNSUPPORTED_SDS40_RECALL_SENTENCE_TYPE("The calculation includes unsupported recalls for SDS40.", MANUAL_ENTRY_JOURNEY_REQUIRED),
  UNSUPPORTED_SDS40_CONSECUTIVE_SDS_BETWEEN_TRANCHE_COMMENCEMENTS(
    "The SDS40 calculation includes unsupported SDS for tranche 2 prisoners, who have been sentenced between tranche commencement dates.",
    MANUAL_ENTRY_JOURNEY_REQUIRED,
  ),
  UNSUPPORTED_OUT_OF_CUSTODY_AT_PROGRESSION_MODEL_COMMENCEMENT(
    "Person was out of custody at Progression commencement. Release dates need to be calculated under SDS40 rules.",
    MANUAL_ENTRY_JOURNEY_REQUIRED,
  ),
  INCORRECT_OFFENCE_ENCOURAGING_OR_ASSISTING(
    "Any offences that include the inchoate ‘Encouraging/ Assisting’ should be recorded as the underlying act, ending in the letter ‘e’.\n" +
      "For example, ‘Encouraging/Assisting’ a Rape SX03001 would be SX03001E.",
    INCORRECT_OFFENCE,
  ),
  INCORRECT_OFFENCE_GENERIC_CONSPIRACY(
    "The offence code CL77036 is a generic conspiracy offence and should not be used.\n" +
      "Any offences that include the inchoate 'Conspiracy' must be recorded as the underlying act, ending in the letter 'C'\n" +
      "For example, Conspiracy to Bribe BA10010 would be BA10010C.",
    INCORRECT_OFFENCE,
  ),
  INCORRECT_OFFENCE_BREACH_97(
    "Breaches of restraining orders committed on or after 01 December 2020 must be sentenced under the 2020 Sentencing Act.\n" +
      "Go to NOMIS and change the offence code from PH97003 to SE20002.",
    INCORRECT_OFFENCE,
  ),
  INCORRECT_SUSPENDED_OFFENCE("Replace this offence in NOMIS with the original offence they were sentenced for, then reload this page.", SUSPENDED_OFFENCE),
  FTR_NO_RETURN_TO_CUSTODY_DATE("A return to custody date must be entered for a fixed term recall sentence.", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  NO_SENTENCES("Prisoner has no sentences"),
  UNABLE_TO_DETERMINE_SHPO_RELEASE_PROVISIONS(
    "The calculation requires release provisions for SHPO SX03, which cannot be determined by the service.",
    MANUAL_ENTRY_JOURNEY_REQUIRED,
  ),
  SE2020_INVALID_OFFENCE_DETAIL(
    "Offence %s falls under the Sentencing Act 2020. The offence date entered is before this offence became law. \n" +
      " Any offences under this act must be on or after 01 December 2020.\n Change the offence date or choose a relevant offence.",
  ),
  SE2020_INVALID_OFFENCE_COURT_DETAIL("Court case %s NOMIS line reference %s offence date is before the offence became law. Change the offence date or choose a relevant offence."),
  REMAND_ON_OR_AFTER_SENTENCE_DATE($$"The from or to date of the remand period for Court case%2$s%3$s for offence %4$s must be earlier than the sentence date %1$s", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.ADJUSTMENTS),
  DATES_MISSING_REQUIRED_TYPE("You cannot select a %s and a %s without a %s"),
  DATES_PAIRINGS_INVALID("%s and %s cannot be selected together"),
  CONCURRENT_CONSECUTIVE_SENTENCES_DURATION("%s years %s months %s weeks %s days", CONCURRENT_CONSECUTIVE),
  CONCURRENT_CONSECUTIVE_SENTENCES_NOTIFICATION("More than one sentence consecutive to the same sentence", CONCURRENT_CONSECUTIVE),
  CONSECUTIVE_SENTENCE_WITH_MULTIPLE_OFFENCES("Sentence with multiple offences is consecutive to another sentence"),
  BROKEN_CONSECUTIVE_CHAINS("You cannot have a sentence consecutive to an inactive sentence."),
  RECALL_MISSING_REVOCATION_DATE("An active recall sentence is present with no associated court event with a Recall to prison \"court outcome\"", ValidationType.VALIDATION, ValidationMessageContentType.PLAIN_TEXT, ValidationFixSource.RECALLS),
  COURT_MARTIAL_WITH_SDS_PLUS("The calculation includes an SDS+ from a military court", MANUAL_ENTRY_JOURNEY_REQUIRED),
  REPATRIATED_PRISONER("The calculation includes a case from a foreign court", MANUAL_ENTRY_JOURNEY_REQUIRED),
  CONSECUTIVE_TO_SENTENCE_IMPOSED_AFTER("Court case %s NOMIS line number %s cannot be consecutive to a sentence that has a later date"),
  REVOCATION_DATE_IN_THE_FUTURE("Revocation date must not be in the future"),
  HDCED_REPEAL("This person has been released on home detention curfew (HDC)", MANUAL_ENTRY_JOURNEY_REQUIRED),
  PROGRESSION_TRANCHE_ONE_ALLOCATION("This person was in Tranche 1 of the Progression Model legislation change", MANUAL_ENTRY_JOURNEY_REQUIRED),
  PROGRESSION_MODEL_SCHEDULE_EXCLUSION("This person has one or more offences that appear on the SA2026 Excluded Offences for Progression Model schedule", MANUAL_ENTRY_JOURNEY_REQUIRED),
  INVALID_NOMIS_OFFENCE_CODE("The offence %s %s%s is invalid.", ValidationType.INVALID_OFFENCE, ValidationMessageContentType.HTML),
  CASE_NOT_FROM_ENGLISH_OR_WELSH_COURT("The calculation includes a case that is not from an English or Welsh court", MANUAL_ENTRY_JOURNEY_REQUIRED),
}
