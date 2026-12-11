package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.integration.wiremock

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.github.tomakehurst.wiremock.stubbing.StubMapping
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.extension.ParameterResolver

class AgencyRegisterApiExtension :
  BeforeAllCallback,
  AfterAllCallback,
  BeforeEachCallback,
  ParameterResolver {
  companion object {
    @JvmField
    val agencyRegisterApi = AgencyRegisterApiMockServer()
  }

  override fun beforeAll(context: ExtensionContext) {
    agencyRegisterApi.start()
  }

  override fun beforeEach(context: ExtensionContext) {
    agencyRegisterApi.resetAll()
    agencyRegisterApi.stubDefaults()
  }

  override fun afterAll(context: ExtensionContext) {
    agencyRegisterApi.stop()
  }

  override fun supportsParameter(parameterContext: ParameterContext, context: ExtensionContext): Boolean = parameterContext.parameter.type == MockAgencyRegisterApiClient::class.java

  override fun resolveParameter(parameterContext: ParameterContext, context: ExtensionContext): Any = MockAgencyRegisterApiClient(agencyRegisterApi)
}

class MockAgencyRegisterApiClient(private val agencyRegisterServer: AgencyRegisterApiMockServer) {
  fun stubPrison(prisonId: String, prisonName: String) = agencyRegisterServer.stubPrison(prisonId, prisonName, true)
}

class AgencyRegisterApiMockServer : WireMockServer(WIREMOCK_PORT) {
  companion object {
    private const val WIREMOCK_PORT = 8338
  }

  fun stubDefaults() {
    stubUnknownPrisons()
    stubActivePrisons("""[${prisonJson("PRIS", "PRIS prison",true)}, ${prisonJson("BXI", "BXI prison",true)}]""")
    stubPrison("PRIS", "PRIS prison", active = true)
    stubPrison("DAI", "DAI prison", active = false)
  }

  fun stubActivePrisons(json: String): StubMapping = stubFor(
    get(urlEqualTo("/prisons/search?active=true"))
      .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(json).withStatus(200)),
  )

  fun stubPrison(prisonId: String, prisonName: String, active: Boolean): StubMapping = stubFor(
    get(urlEqualTo("/prisons/id/$prisonId"))
      .atPriority(1)
      .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(prisonJson(prisonId, prisonName, active)).withStatus(200)),
  )

  private fun stubUnknownPrisons(): StubMapping = stubFor(
    get(urlPathMatching("/prisons/id/[^/]+"))
      .atPriority(10)
      .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"status":404,"userMessage":"Prison not found"}""").withStatus(404)),
  )

  private fun prisonJson(prisonId: String, prisonName: String, active: Boolean) = """{"prisonId":"$prisonId","prisonName":"$prisonName","active":$active,"male":true,"female":false,"contracted":false,"lthse":false,"types":[],"categories":[],"addresses":[],"operators":[]}"""
}
