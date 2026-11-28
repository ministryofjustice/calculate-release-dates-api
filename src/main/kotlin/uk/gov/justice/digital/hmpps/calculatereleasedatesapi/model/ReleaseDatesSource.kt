package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import io.swagger.v3.oas.annotations.media.Schema
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.SourceType

data class ReleaseDatesSource(
  @Schema(description = "The release date type", example = "BOOKING")
  val type: SourceType,
  @Schema(description = "The id of the booking the calculation of operative sentence envelope considered the sentences from", example = "123456789")
  val bookingId: Number,
)
