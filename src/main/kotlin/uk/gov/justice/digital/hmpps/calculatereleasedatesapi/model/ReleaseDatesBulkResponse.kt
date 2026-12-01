package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

data class ReleaseDatesBulkResponse(
  val releaseDates: List<ReleaseDates>? = emptyList(),
  val notFound: List<String>? = emptyList(),
)
