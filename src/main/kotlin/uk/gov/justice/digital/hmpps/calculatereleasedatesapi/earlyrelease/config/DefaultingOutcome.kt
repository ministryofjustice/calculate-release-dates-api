package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.earlyrelease.config

enum class DefaultingOutcome {
  RETAINED_PRE_LEGISLATION_DATE,
  RETAINED_POST_LEGISLATION_DATE,
  DEFAULTED_TO_EARLIEST_APPLICABLE_DATE,
}
