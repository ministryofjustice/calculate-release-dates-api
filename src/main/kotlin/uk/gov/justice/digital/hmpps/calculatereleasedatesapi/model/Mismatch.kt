package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationMessage

data class Mismatch(
  var isMatch: Boolean,
  var isValid: Boolean,
  var calculatedReleaseDates: CalculatedReleaseDates? = null,
  var messages: List<ValidationMessage> = emptyList(),
  var calculationResult: CalculationResult? = null,
  var type: MismatchType,
)
