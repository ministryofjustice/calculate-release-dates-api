package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.calculation

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.params.provider.Arguments
import org.skyscreamer.jsonassert.JSONAssert
import org.skyscreamer.jsonassert.JSONCompareMode
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.ActiveProfiles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.TestUtil
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.TestUtil.Companion.overrideFeatureTogglesForTest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.FeatureToggles
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CalculationStatus.PRELIMINARY
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.SpringTestBase
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.AffectedBySdsLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculatedReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationBreakdown
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationOutput
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationReasonDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ERSLegislation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource.ExpectedSentenceLevelDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource.JsonTransformation
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.CalculationService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.CalculationTransactionalService
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.CalculationTransactionalServiceTest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.CalculationTransactionalServiceTest.Companion.CALCULATION_REASON
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.ValidationMessage
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.validation.validator.PostCalculationValidator
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.fail

@ActiveProfiles("calculation-params")
abstract class CalculationExampleTests : SpringTestBase() {
  protected val jsonTransformation = JsonTransformation()

  @Autowired
  private lateinit var calculationService: CalculationService

  @Autowired
  private lateinit var calculationTransactionalService: CalculationTransactionalService

  @Autowired
  private lateinit var validators: List<PostCalculationValidator>

  @Autowired
  private lateinit var featureToggles: FeatureToggles

  protected fun `Test Example`(
    example: String,
  ) {
    log.info("Testing example $example")
    val calculationTestFile = jsonTransformation.loadCalculationTestFile("overall_calculation/$example")
    overrideFeatureTogglesForTest(calculationTestFile, featureToggles)
    val calculatedReleaseDates: CalculationOutput
    val returnedValidationMessages: List<ValidationMessage>
    try {
      calculatedReleaseDates = calculationService
        .calculateReleaseDates(calculationTestFile.booking, calculationTestFile.userInputs, calculateSentenceLevelDates = true)

      returnedValidationMessages = validators.flatMap { it.validate(calculatedReleaseDates, calculationTestFile.booking) }
        .distinct()
    } catch (e: Exception) {
      if (!calculationTestFile.error.isNullOrEmpty()) {
        assertEquals(calculationTestFile.error, e.javaClass.simpleName)
        return
      } else {
        throw e
      }
    }
    log.info(
      "Example $example outcome BookingCalculation: {}",
      TestUtil.objectMapper().writeValueAsString(calculatedReleaseDates),
    )
    if (calculationTestFile.expectedValidationException != null) {
      val expectedExceptions = calculationTestFile.expectedValidationException.split("|")
      assertThat(returnedValidationMessages)
        .describedAs("Expected validation exceptions")
        .hasSize(expectedExceptions.size)
      expectedExceptions.forEachIndexed { index, exception ->
        assertThat(returnedValidationMessages[index].code.toString()).isEqualTo(exception)
        calculationTestFile.expectedValidationMessage?.let {
          assertThat(
            returnedValidationMessages[index].message,
          ).isEqualTo(it)
        }
      }
    } else if (returnedValidationMessages.isNotEmpty()) {
      fail("Validation messages were returned: $returnedValidationMessages")
    } else {
      val expectedResult = jsonTransformation.loadCalculationResult(example)
      if (expectedResult.skipAssertingDates != true) {
        assertEquals(
          expectedResult.dates!!.entries.sortedBy { it.key },
          calculatedReleaseDates.calculationResult.dates.entries.sortedBy { it.key },
        )
        assertEquals(
          expectedResult.effectiveSentenceLength,
          calculatedReleaseDates.calculationResult.effectiveSentenceLength,
        )
      }
      if (expectedResult.sdsEarlyReleaseAllocatedTranche != null) {
        assertEquals(
          expectedResult.sdsEarlyReleaseAllocatedTranche,
          calculatedReleaseDates.calculationResult.sdsEarlyReleaseAllocatedTranche,
        )
        assertEquals(
          expectedResult.sdsEarlyReleaseTranche,
          calculatedReleaseDates.calculationResult.sdsEarlyReleaseTranche,
        )
      }
      if (expectedResult.trancheAllocationByLegislationName != null) {
        assertEquals(
          expectedResult.trancheAllocationByLegislationName,
          calculatedReleaseDates.calculationResult.trancheAllocationByLegislationName,
        )
      }
      if (calculationTestFile.assertSds40 == true) {
        assertThat(calculatedReleaseDates.calculationResult.affectedBySds40)
          .describedAs("affectedBySds40")
          .isEqualTo(expectedResult.affectedBySds40)
      }
      val progressionModel = jsonTransformation.mapper.readTree(
        jsonTransformation.getJsonTest("$example.json", "overall_calculation_response"),
      ).get("affectedByProgressionModel")
      if (progressionModel != null && progressionModel.isNull) {
        assertThat(calculatedReleaseDates.calculationResult.affectedByProgressionModel)
          .describedAs("affectedByProgressionModel")
          .isNull()
      } else if (expectedResult.affectedByProgressionModel != null) {
        assertThat(calculatedReleaseDates.calculationResult.affectedByProgressionModel)
          .describedAs("affectedByProgressionModel")
          .isEqualTo(expectedResult.affectedByProgressionModel)
      }
    }
  }

  protected fun `Test Sentence Level Dates Example`(
    example: String,
  ) {
    log.info("Testing sentence level dates example $example")
    val calculationTestFile = jsonTransformation.loadCalculationTestFile("overall_calculation/$example")
    overrideFeatureTogglesForTest(calculationTestFile, featureToggles)
    val calculatedReleaseDates = calculationService
      .calculateReleaseDates(calculationTestFile.booking, calculationTestFile.userInputs, calculateSentenceLevelDates = true)
    val expected = jsonTransformation.loadExpectedSentenceLevelDates(example)
    val actual = calculatedReleaseDates.sentenceLevelDates.map {
      ExpectedSentenceLevelDates(
        identifier = it.sentence.identifier.toString(),
        impactsFinalReleaseDate = it.impactsFinalReleaseDate,
        dates = it.dates,
        groupIndex = it.groupIndex,
        releaseMultiplier = it.releaseMultiplier,
        awardedDuringCustody = it.awardedDuringCustody,
        awardedAfterDeterminateRelease = it.awardedAfterDeterminateRelease,
      )
    }
    assertThat(actual).containsExactlyInAnyOrderElementsOf(expected.sentenceLevelDates)
  }

  fun `Test UX Example Breakdowns`(
    example: String,
  ) {
    log.info("Testing example breakdown $example")
    val calculationTestFile = jsonTransformation.loadCalculationTestFile("overall_calculation/$example")
    overrideFeatureTogglesForTest(calculationTestFile, featureToggles)
    val expectedCalculation = jsonTransformation.loadCalculationResult(example)

    val calculationBreakdown: CalculationBreakdown?
    try {
      calculationBreakdown = calculationTransactionalService.calculateWithBreakdown(
        calculationTestFile.booking,
        CalculatedReleaseDates(
          expectedCalculation.dates!!,
          -1,
          -1,
          "",
          PRELIMINARY,
          calculationReference = UUID.randomUUID(),
          calculationReason = CalculationReasonDto.from(CALCULATION_REASON),
          calculationDate = LocalDate.of(2024, 1, 1),
        ),
        calculationTestFile.userInputs,
      )
    } catch (e: Exception) {
      if (!calculationTestFile.error.isNullOrEmpty()) {
        Assertions.assertEquals(calculationTestFile.error, e.javaClass.simpleName)
        return
      } else {
        throw e
      }
    }
    CalculationTransactionalServiceTest.log.info(
      "Example $example outcome CalculationBreakdown: {}",
      TestUtil.objectMapper().writeValueAsString(calculationBreakdown),
    )
    val actualJson: String? = TestUtil.objectMapper().writeValueAsString(calculationBreakdown)
    val expectedJson: String =
      jsonTransformation.getJsonTest("$example.json", "calculation_breakdown_response")

    JSONAssert.assertEquals(
      expectedJson,
      actualJson,
      JSONCompareMode.LENIENT,
    )

    assertThat(calculationBreakdown)
      .usingRecursiveComparison()
      .ignoringFieldsOfTypes(AffectedBySdsLegislation::class.java, ERSLegislation::class.java) // not written in JSON so ignored in test
      .isEqualTo(jsonTransformation.loadCalculationBreakdown(example))
  }

  companion object {
    val log: Logger = LoggerFactory.getLogger(this::class.java)

    fun getTestCasesFromDir(dir: File, excluded: List<String>, params: String?): Stream<Arguments> {
      val args = mutableListOf<String>()
      JsonTransformation().doAllInDir(
        dir,
      ) {
        val arg = it.path.replace(dir.path + "/", "").replace(".json", "")
        if (!excluded.contains(arg)) {
          if (params != null) {
            try {
              val file = JsonTransformation().loadCalculationTestFile("overall_calculation/$arg")
              if (file.params == params) {
                args.add(arg)
              }
            } catch (_: Exception) {
              // Error with the JSON test file. Ignore it here and it will be picked up and ran within the test with a better log message.
              log.error("FAILED TO LOAD FILE: $arg")
              args.add(arg)
            }
          } else {
            args.add(arg)
          }
        }
      }
      return args.distinct().sorted().stream().map { Arguments.of(it) }
    }
  }
}
