package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model

import io.swagger.v3.oas.annotations.media.Schema

data class ERSCriteria(
  @Schema(description = "The date was calculated using the algorithm from this legislation")
  val applicableLegislation: ERSLegislation,
  @Schema(description = "Which strategy should be applied when selecting an ERSED across multiple sentences")
  val selectionStrategy: ERSSelectionStrategy,
)
