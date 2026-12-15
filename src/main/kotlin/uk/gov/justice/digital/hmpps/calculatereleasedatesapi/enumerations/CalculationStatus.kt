package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations

enum class CalculationStatus {
  PRELIMINARY,
  CONFIRMED,
  ERROR,
  TEST,
  RECORD_A_RECALL,
  BULK,
  OVERRIDDEN,

  // orphaned calculation requests could have occurred in the past when a calc failed to write to NOMIS but was still written as a confirmed calc in CRDS. This was due to a CRDS bug but
  // we need to prevent them being used in future latest calcs if they were never written to NOMIS as they may have skipped assurance processes as a result.
  // These were identified during migration of calculations from NOMIS.
  ORPHANED,
}
