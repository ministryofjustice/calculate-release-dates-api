package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.MappingBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder
import com.github.tomakehurst.wiremock.stubbing.StubMapping
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.extension.ParameterResolver
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.TestUtil
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.CaseLoadType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.CaseLoad
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.NomisCalculationReason
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.OffenderKeyDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.SentenceCalculationSummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.LatestBooking
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonApiSentenceAndOffences
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.PrisonerDetails
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.PrisonPeriod
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.PrisonerInPrisonSummary
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.external.prisonapi.SentenceDetail
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource.JsonTransformation

/*
    This class mocks the prison-api.
    JSON files exist in 'src/test/resources/test_data/api_integration
    Add files to any sub-directory to automatically stub rest calls. The file name will act as the prisoner id.
    The hashcode of the prisoner id string, will be the booking id.
    Once a file is added to any of the directories, all calls will be stubbed, if not all directories have an
    entry for the given prisoner id, the mock will fallback to a default json file.
 */
class PrisonApiExtension :
  BeforeAllCallback,
  AfterAllCallback,
  BeforeEachCallback,
  ParameterResolver {
  companion object {
    @JvmField
    val prisonApi = PrisonApiMockServer()
    const val DEFAULT = "default"
    val log: Logger = LoggerFactory.getLogger(this::class.java)
    private val DEFAULT_CASELOAD = CaseLoad("ABC", "ABC", CaseLoadType.INST, null, currentlyActive = true)
  }

  private val jsonTransformation = JsonTransformation()
  private val objectMapper = TestUtil.objectMapper()
  private val mockPrisonService = MockPrisonService(prisonApi, objectMapper)

  override fun beforeAll(context: ExtensionContext) {
    prisonApi.start()

    val prisoners = jsonTransformation.getAllPrisonerDetails()
    val defaultPrisoner = prisoners[DEFAULT]!!

    val v1Sentences = jsonTransformation.getAllSentenceAndOffencesJson("1")
    val defaultSentence = v1Sentences[DEFAULT]!!

    val finePayments = jsonTransformation.getAllOffenderFinePaymentsJson()
    val defaultFinePayment = finePayments[DEFAULT]!!

    val externalMovements = jsonTransformation.getAllExternalMovementsJson()
    val defaultExternalMovements = externalMovements[DEFAULT]!!

    val prisonerInPrisonSummaries = jsonTransformation.getAllPrisonerInPrison()

    val returnToCustodyDates = jsonTransformation.getAllReturnToCustodyDatesJson()

    val allPrisoners = jsonTransformation.getAllIntegrationPrisonerNames().distinct()
    allPrisoners.forEach {
      val bookingId = it.hashCode().toLong()
      val prisoner = if (prisoners.containsKey(it)) {
        log.info("Stubbing prisoner details prisonerId $it, from file $it")
        // There is a matching json for the prisoner
        prisoners[it]!!.copy(bookingId = bookingId, offenderNo = it)
      } else {
        log.info("Stubbing prisoner details prisonerId $it, from file $DEFAULT")
        // There is no matching json for the prisoner for this adjustment/offence. Use the generic prisoner
        defaultPrisoner.copy(bookingId = bookingId, offenderNo = it)
      }
      prisonApi.stubGetPrisonerDetails(it, objectMapper.writeValueAsString(prisoner))

      val sentence = if (v1Sentences.containsKey(it)) {
        log.info("Stubbing sentences prisonerId $it, bookingId $bookingId from file $it")
        v1Sentences[it]!!
      } else {
        log.info("Stubbing sentences prisonerId $it, bookingId $bookingId from file $DEFAULT")
        defaultSentence
      }
      prisonApi.stubGetSentencesAndOffences(bookingId, sentence)

      if (returnToCustodyDates.containsKey(it)) {
        log.info("Stubbing return to custody prisonerId $it, bookingId $bookingId from file $it")
        prisonApi.stubGetReturnToCustody(bookingId, returnToCustodyDates[it]!!)
      } else {
        log.info("No return to custody to stub for prisonerId $it, bookingId $bookingId")
        prisonApi.stubGetReturnToCustodyNotFound(bookingId)
      }

      val finePayment = if (finePayments.containsKey(it)) {
        log.info("Stubbing offender fine payments prisonerId $it,from file $it")
        finePayments[it]!!
      } else {
        log.info("Stubbing offender fine payments prisonerId $it, from file $DEFAULT")
        defaultFinePayment
      }
      prisonApi.stubOffenderFinePayments(bookingId, finePayment)

      val externalMovement = if (externalMovements.containsKey(it)) {
        log.info("Stubbing external movements prisonerId $it, from file $it")
        externalMovements[it]!!
      } else {
        log.info("Stubbing external movements prisonerId $it, from file $DEFAULT")
        defaultExternalMovements
      }
      prisonApi.stubExternalMovements(it, externalMovement)

      prisonApi.stubPostOffenderDates(bookingId)

      if (prisonerInPrisonSummaries.containsKey(it)) {
        log.info("Stubbing prisoner in prison summary $it, from file $it")
        prisonApi.stubGetPrisonerInPrisonSummary(it, prisonerInPrisonSummaries[it]!!)
      } else {
        log.info("Stubbing prisoner in prison summary $it, from default booking.")
        prisonApi.stubGetPrisonerInPrisonSummary(it, listOf(bookingId))
      }

      val prisonCalculablePrisonersJson = jsonTransformation.getAllPrisonCalculablePrisonersJson()

      prisonCalculablePrisonersJson.forEach { (key, value) ->
        prisonApi.stubPrisonCalculablePrisoners(key, value)
      }
    }
  }

  override fun beforeEach(context: ExtensionContext) {
    mockPrisonService
      .withCaseLoadsForMe(DEFAULT_CASELOAD, CaseLoad("PRIS", "PRIS", CaseLoadType.INST, null, currentlyActive = true))
    prisonApi.resetRequests()
  }

  override fun afterAll(context: ExtensionContext) {
    prisonApi.stop()
  }

  override fun supportsParameter(parameterContext: ParameterContext, context: ExtensionContext): Boolean = parameterContext.parameter.type == MockPrisonService::class.java

  override fun resolveParameter(parameterContext: ParameterContext, context: ExtensionContext): Any = MockPrisonService(prisonApi, objectMapper)
}

class MockPrisonService(
  private val prisonApi: PrisonApiMockServer,
  private val objectMapper: ObjectMapper,
) {
  fun withCaseLoadsForMe(vararg caseloads: CaseLoad): MockPrisonService {
    prisonApi.stubCaseloads(objectMapper.writeValueAsString(caseloads.toList()))
    return this
  }

  fun withNomisCalculationReasons(reasons: List<NomisCalculationReason>): MockPrisonService {
    prisonApi.stubNomisCalculationReason(objectMapper.writeValueAsString(reasons))
    return this
  }

  fun withStub(mappingBuilder: MappingBuilder): StubMapping = prisonApi.stubFor(mappingBuilder)

  fun stubSentenceDetails(bookingId: Long, sentenceDetail: SentenceDetail) {
    withStub(
      get("/api/bookings/$bookingId/sentenceDetail")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(objectMapper.writeValueAsString(sentenceDetail))
            .withStatus(200),
        ),
    )
  }

  fun stubKeyDates(bookingId: Long, offenderKeyDates: OffenderKeyDates) {
    withStub(
      get("/api/offender-dates/$bookingId")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(objectMapper.writeValueAsString(offenderKeyDates))
            .withStatus(200),
        ),
    )
  }

  fun stubKeyDatesNotFound(bookingId: Long) {
    withStub(
      get("/api/offender-dates/$bookingId")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withStatus(404),
        ),
    )
  }

  fun stubHistoricCalculations(prisonerId: String, calcs: List<SentenceCalculationSummary>) {
    withStub(
      get("/api/offender-dates/calculations/$prisonerId")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(objectMapper.writeValueAsString(calcs))
            .withStatus(200),
        ),
    )
  }

  fun stubLatestBookingIds(bookings: List<LatestBooking>) {
    withStub(
      post("/api/bookings/latest-booking-ids")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(objectMapper.writeValueAsString(bookings))
            .withStatus(200),
        ),
    )
  }

  fun stubPrisoner(prisonerDetails: PrisonerDetails) {
    withStub(
      get("/api/offenders/${prisonerDetails.offenderNo}")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(objectMapper.writeValueAsString(prisonerDetails))
            .withStatus(200),
        ),
    )
  }

  fun stubPrisonerNotFound(offenderNo: String) {
    withStub(
      get("/api/offenders/$offenderNo")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withStatus(404),
        ),
    )
  }

  fun stubPrisonerWithNoBooking(offenderNo: String) {
    withStub(
      get("/api/offenders/$offenderNo")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody("""{"offenderNo": "$offenderNo", "dateOfBirth": "2001-02-03"}""")
            .withStatus(200),
        ),
    )
  }

  fun stubPostOffenderDates(bookingId: Long): StubMapping = prisonApi.stubPostOffenderDates(bookingId)

  fun stubPostOffenderDatesFails(bookingId: Long): StubMapping = prisonApi.stubPostOffenderDatesFails(bookingId)

  fun verify(requestPatternBuilder: RequestPatternBuilder) {
    prisonApi.verify(requestPatternBuilder)
  }
}

class PrisonApiMockServer : WireMockServer(WIREMOCK_PORT) {
  companion object {
    private const val WIREMOCK_PORT = 8332
  }

  fun stubGetPrisonerDetails(prisonerId: String, json: String): StubMapping = stubFor(
    get("/api/offenders/$prisonerId")
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubGetSentencesAndOffences(bookingId: Long, json: String): StubMapping {
    val sentences = TestUtil.objectMapper().readValue(json, object : TypeReference<List<PrisonApiSentenceAndOffences>>() {})
    val jsonWithCorrectBookings = sentences.map { it.copy(bookingId = bookingId) }
    return stubFor(
      get("/api/offender-sentences/booking/$bookingId/sentences-and-offences")
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(TestUtil.objectMapper().writeValueAsString(jsonWithCorrectBookings))
            .withStatus(200),
        ),
    )
  }

  fun stubGetReturnToCustody(bookingId: Long, json: String): StubMapping = stubFor(
    get("/api/bookings/$bookingId/fixed-term-recall")
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubGetReturnToCustodyNotFound(bookingId: Long): StubMapping = stubFor(
    get("/api/bookings/$bookingId/fixed-term-recall")
      .willReturn(
        aResponse()
          .withStatus(404)
          .withHeader("Content-Type", "application/json")
          .withBody("""{"error": "Fixed Term Recall details not found"}"""),
      ),
  )

  fun stubPostOffenderDates(bookingId: Long): StubMapping = stubFor(
    post("/api/offender-dates/$bookingId")
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withStatus(200),
      ),
  )

  fun stubPostOffenderDatesFails(bookingId: Long): StubMapping = stubFor(
    post("/api/offender-dates/$bookingId")
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withStatus(500),
      ),
  )

  fun stubOffenderFinePayments(bookingId: Long, json: String): StubMapping = stubFor(
    get("/api/offender-fine-payment/booking/$bookingId")
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubExternalMovements(prisonerId: String, json: String): StubMapping = stubFor(
    get(urlPathEqualTo("/api/movements/offender/$prisonerId"))
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubPrisonCalculablePrisoners(establishmentId: String, json: String): StubMapping = stubFor(
    get("/api/prison/$establishmentId/booking/latest/paged/calculable-prisoner?page=0")
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubCaseloads(json: String): StubMapping = stubFor(
    get(urlPathEqualTo("/api/users/me/caseLoads"))
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubAgencies(agencyType: String, json: String): StubMapping = stubFor(
    get(urlPathEqualTo("/api/agencies/type/$agencyType"))
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubNomisCalculationReason(json: String): StubMapping = stubFor(
    get(urlPathEqualTo("/api/reference-domains/domains/CALC_REASON/codes"))
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubGetPrisonerInPrisonSummary(prisonerId: String, json: String): StubMapping = stubFor(
    get(urlPathEqualTo("/api/offenders/$prisonerId/prison-timeline"))
      .willReturn(
        aResponse()
          .withHeader("Content-Type", "application/json")
          .withBody(json)
          .withStatus(200),
      ),
  )

  fun stubGetPrisonerInPrisonSummary(prisonerId: String, bookingIds: List<Long>): StubMapping = stubGetPrisonerInPrisonSummary(
    prisonerId,
    TestUtil.objectMapper().writeValueAsString(
      PrisonerInPrisonSummary(
        prisonerId,
        bookingIds.mapIndexed { index, it ->
          PrisonPeriod(
            bookNumber = "ABC" + it,
            bookingSequence = index,
            bookingId = it,
          )
        },
      ),
    ),
  )
}
