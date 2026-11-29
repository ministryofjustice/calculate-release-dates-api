package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

data class ReleaseDatesBulkResponse(
  val releaseDates: List<ReleaseDates>,
  val notFound: List<String>? = emptyList()
)
