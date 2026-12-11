package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration

import com.fasterxml.jackson.databind.ObjectMapper
import org.awaitility.kotlin.await
import org.awaitility.kotlin.matches
import org.awaitility.kotlin.untilCallTo
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.reactive.server.expectBody
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.containers.localstack.LocalStackContainer
import org.testcontainers.containers.localstack.LocalStackContainer.Service
import org.testcontainers.utility.DockerImageName
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.entity.ComparisonPerson
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ComparisonStatus
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ComparisonType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.DiscrepancyCategory
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.DiscrepancyImpact
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.DiscrepancyPriority
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.DiscrepancySubCategory
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.AdjustmentsApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.AgencyRegisterApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.BankHolidayApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.ManageOffencesApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.ManageUsersApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.NomisSyncMappingApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.OAuthExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock.PrisonApiExtension
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculatedReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationFragments
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationRequestModel
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CalculationUserInputs
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ComparisonDiscrepancySummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ComparisonDto
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ComparisonOverview
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CreateComparisonDiscrepancyRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.DiscrepancyCause
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.GenuineOverrideCreatedResponse
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.GenuineOverrideRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ManualCalculationResponse
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ManualEntryRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ManuallyEnteredDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.PrisonerCalculationOverview
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.RecordARecallDecisionResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.RecordARecallRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.RecordARecallValidationResult
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SubmitCalculationRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.ComparisonInput
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationMigrationRequest
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.migration.LegacySentenceCalculationMigrationResponse
import uk.gov.justice.hmpps.test.kotlin.auth.JwtAuthorisationHelper

/*
** The abstract parent class for integration tests.
**
**  It supplies : -
**     - The SpringBootTest annotation.
**     - The active profile "test"
**     - An extension class providing a Wiremock hmpps-auth server.
**     - A JwtAuthHelper function.
**     - A WebTestClient.
**     - An ObjectMapper called mapper.
**     - A logger.
*/

@ExtendWith(
  OAuthExtension::class,
  PrisonApiExtension::class,
  BankHolidayApiExtension::class,
  ManageOffencesApiExtension::class,
  AdjustmentsApiExtension::class,
  NomisSyncMappingApiExtension::class,
  ManageUsersApiExtension::class,
  AgencyRegisterApiExtension::class,
)
@SpringBootTest(webEnvironment = RANDOM_PORT, properties = ["feature-toggles.use-agency-register-for-prison-names=true"])
@Import(TestBuildPropertiesConfiguration::class)
@ActiveProfiles("test")
@AutoConfigureWebTestClient
open class IntegrationTestBase internal constructor() {

  @Value("\${spring.datasource.url}")
  lateinit var dbConnectionString: String

  @Value("\${spring.datasource.username}")
  lateinit var dbUsername: String

  @Value("\${spring.datasource.password}")
  lateinit var dbPassword: String

  @Autowired
  lateinit var webTestClient: WebTestClient

  @Autowired
  lateinit var jwtAuthHelper: JwtAuthorisationHelper

  @Autowired
  lateinit var objectMapper: ObjectMapper

  internal fun setAuthorisation(
    user: String = "test-client",
    roles: List<String> = listOf(),
  ): (HttpHeaders) -> Unit = jwtAuthHelper.setAuthorisationHeader(clientId = "calculate-release-dates-admin", username = user, roles = roles)

  protected fun createPreliminaryCalculation(
    prisonerId: String,
    request: CalculationRequestModel = CalculationRequestModel(calculationReasonId = 1L, calculationUserInputs = CalculationUserInputs()),
  ): CalculatedReleaseDates = webTestClient.post()
    .uri("/calculation/$prisonerId")
    .accept(MediaType.APPLICATION_JSON)
    .bodyValue(request)
    .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(CalculatedReleaseDates::class.java)
    .returnResult().responseBody!!

  protected fun createCalculationForRecordARecall(prisonerId: String, recordARecallRequest: RecordARecallRequest): RecordARecallDecisionResult = webTestClient.post()
    .uri("/record-a-recall/$prisonerId/decision")
    .accept(MediaType.APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__RECALL__CALCULATE__RW")))
    .bodyValue(recordARecallRequest)
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(RecordARecallDecisionResult::class.java)
    .returnResult().responseBody!!

  protected fun validateForRecordARecall(prisonerId: String): RecordARecallValidationResult = webTestClient.get()
    .uri("/record-a-recall/$prisonerId/validate")
    .accept(MediaType.APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__RECALL__CALCULATE__RW")))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(RecordARecallValidationResult::class.java)
    .returnResult().responseBody!!

  protected fun createConfirmCalculationForPrisoner(
    calculationRequestId: Long,
  ): CalculatedReleaseDates = createConfirmCalculationForPrisoner(calculationRequestId, emptyList())

  protected fun createConfirmCalculationForPrisoner(
    calculationRequestId: Long,
    approvedDates: List<ManuallyEnteredDate>,
  ): CalculatedReleaseDates = webTestClient.post()
    .uri("/calculation/confirm/$calculationRequestId")
    .accept(MediaType.APPLICATION_JSON)
    .contentType(MediaType.APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
    .bodyValue(objectMapper.writeValueAsString(SubmitCalculationRequest(CalculationFragments("<p>BREAKDOWN</p>"), approvedDates)))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(CalculatedReleaseDates::class.java)
    .returnResult().responseBody!!

  protected fun createManualCalculation(prisonerId: String, request: ManualEntryRequest) = webTestClient.post()
    .uri("/manual-calculation/$prisonerId")
    .bodyValue(request)
    .accept(MediaType.APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(ManualCalculationResponse::class.java)
    .returnResult().responseBody!!

  protected fun createGenuineOverride(calculationRequestIdToOverride: Long, request: GenuineOverrideRequest) = webTestClient.post()
    .uri("/genuine-override/calculation/$calculationRequestIdToOverride")
    .accept(MediaType.APPLICATION_JSON)
    .bodyValue(request)
    .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATES_CALCULATOR")))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(GenuineOverrideCreatedResponse::class.java)
    .returnResult().responseBody!!

  protected fun createComparison(prisonId: String, comparisonType: ComparisonType = ComparisonType.ESTABLISHMENT_FULL, completeStatus: ComparisonStatus = ComparisonStatus.COMPLETED, username: String = "test-client"): ComparisonDto {
    val request = ComparisonInput(emptyMap(), prisonId, comparisonType)
    val result = webTestClient.post()
      .uri("/comparison")
      .accept(MediaType.APPLICATION_JSON)
      .bodyValue(request)
      .headers(setAuthorisation(user = username, roles = listOf("ROLE_RELEASE_DATE_COMPARER")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(MediaType.APPLICATION_JSON)
      .expectBody(ComparisonDto::class.java)
      .returnResult().responseBody!!
    await untilCallTo { getComparison(result.comparisonShortReference) } matches {
      it!!.comparisonStatus.name == completeStatus.name
    }
    return result
  }
  protected fun getComparison(comparisonRef: String): ComparisonOverview = webTestClient.get()
    .uri("/comparison/{comparisonId}", comparisonRef)
    .accept(MediaType.APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATE_COMPARER")))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody(ComparisonOverview::class.java)
    .returnResult().responseBody!!

  protected fun createComparisonPersonDiscrepancy(comparison: ComparisonDto, comparisonPerson: ComparisonPerson): ComparisonDiscrepancySummary {
    val discrepancyCauses = listOf(DiscrepancyCause(DiscrepancyCategory.PED, DiscrepancySubCategory.DATE_NOT_CALCULATED))
    val request = CreateComparisonDiscrepancyRequest(DiscrepancyImpact.POTENTIAL_UNLAWFUL_DETENTION, discrepancyCauses, "detail", DiscrepancyPriority.HIGH_RISK, "action")
    val result = webTestClient.post()
      .uri("/comparison/{comparisonReference}/mismatch/{mismatchReference}/discrepancy", comparison.comparisonShortReference, comparisonPerson.shortReference)
      .accept(MediaType.APPLICATION_JSON)
      .bodyValue(request)
      .headers(setAuthorisation(roles = listOf("ROLE_RELEASE_DATE_COMPARER")))
      .exchange()
      .expectStatus().isOk
      .expectHeader().contentType(MediaType.APPLICATION_JSON)
      .expectBody(ComparisonDiscrepancySummary::class.java)
      .returnResult().responseBody!!
    return result
  }
  protected fun getPrisonerOverview(prisonerId: String) = webTestClient.get()
    .uri("/calculation/$prisonerId/overview")
    .accept(MediaType.APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("CALCULATE_RELEASE_DATES__CALCULATE__RO")))
    .exchange()
    .expectStatus().isOk
    .expectHeader().contentType(MediaType.APPLICATION_JSON)
    .expectBody<PrisonerCalculationOverview>()
    .returnResult().responseBody!!

  protected fun migrateAPrisoner(request: LegacySentenceCalculationMigrationRequest, prisonerId: String) = webTestClient.post()
    .uri("/legacy-sentence-calculation/migrate/$prisonerId")
    .accept(APPLICATION_JSON)
    .contentType(APPLICATION_JSON)
    .headers(setAuthorisation(roles = listOf("ROLE_CALCULATE_RELEASE_DATES__LEGACY_SENTENCE_CALCULATION__RW")))
    .bodyValue(request)
    .exchange()
    .expectStatus().isOk
    .expectBody<LegacySentenceCalculationMigrationResponse>()
    .returnResult().responseBody!!

  companion object {
    @JvmStatic
    private val localStackContainer: LocalStackContainer =
      LocalStackContainer(DockerImageName.parse("localstack/localstack:3"))
        .apply {
          withEnv("DEFAULT_REGION", "eu-west-2")
          withServices(Service.SNS, Service.SQS)
        }

    @JvmStatic
    private val postgresContainer = PostgreSQLContainer<Nothing>("postgres:18")
      .apply {
        withUsername("court_data_ingestion")
        withPassword("court_data_ingestion")
        withDatabaseName("court_data_ingestion")
        withReuse(true)
      }

    @BeforeAll
    @JvmStatic
    fun startContainers() {
      localStackContainer.start()
      postgresContainer.start()
    }

    @JvmStatic
    @DynamicPropertySource
    fun properties(registry: DynamicPropertyRegistry) {
      registry.add("hmpps.sqs.localstackUrl") { localStackContainer.getEndpointOverride(Service.SNS).toString() }
      registry.add("hmpps.sqs.region") { localStackContainer.region }
      registry.add("spring.datasource.url") { postgresContainer.jdbcUrl }
      registry.add("spring.datasource.username") { postgresContainer.username }
      registry.add("spring.datasource.password") { postgresContainer.password }
      registry.add("spring.flyway.url") { postgresContainer.jdbcUrl }
      registry.add("spring.flyway.user") { postgresContainer.username }
      registry.add("spring.flyway.password") { postgresContainer.password }

      System.setProperty("aws.region", localStackContainer.region)
    }
  }
}
