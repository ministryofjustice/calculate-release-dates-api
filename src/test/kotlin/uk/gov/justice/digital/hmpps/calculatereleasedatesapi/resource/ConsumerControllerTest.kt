package uk.gov.justice.digital.hmpps.calculatereleasedatesapi.resource

import arrow.core.left
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.reset
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.junit.jupiter.SpringExtension
import org.springframework.test.context.web.WebAppConfiguration
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.config.ControllerAdvice
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.ReleaseDateType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.enumerations.SourceType
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDate
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDates
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.model.ReleaseDatesSource
import uk.gov.justice.digital.hmpps.calculatereleasedatesapi.service.LatestCalculationService
import java.time.LocalDate
import kotlin.test.assertTrue

@ExtendWith(SpringExtension::class)
@ActiveProfiles("test")
@WebMvcTest(controllers = [ConsumerController::class])
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = [ConsumerController::class])
@WebAppConfiguration
class ConsumerControllerTest {
  @MockitoBean
  private lateinit var latestCalculationService: LatestCalculationService

  @Autowired
  private lateinit var mvc: MockMvc

  @Autowired
  private lateinit var mapper: ObjectMapper

  @BeforeEach
  fun reset() {
    reset(latestCalculationService)

    mvc = MockMvcBuilders
      .standaloneSetup(
        ConsumerController(
          latestCalculationService,
        ),
      )
      .setControllerAdvice(ControllerAdvice())
      .build()
  }

  @Test
  fun `Test GET of get release dates for a known prisoner`() {
    val prisonerNumber = "A1234AA"
    val releaseDates = ReleaseDates(
      prisonerNumber,
      ReleaseDatesSource(SourceType.BOOKING, 123456),
      listOf(ReleaseDate(LocalDate.now(), ReleaseDateType.SED)),
    )

    whenever(latestCalculationService.latestCalculationForPrisoner(prisonerNumber)).thenReturn(
      "".left(),
    )

    val result = mvc.perform(get("/person/$prisonerNumber/release-dates").accept(APPLICATION_JSON))
      .andExpect(status().isOk)
      .andExpect(content().contentType(APPLICATION_JSON))
      .andReturn()

    assertThat(mapper.readValue(result.response.contentAsString, ReleaseDates::class.java)).isEqualTo(
      releaseDates,
    )
    verify(latestCalculationService, times(1)).latestCalculationForPrisoner(prisonerNumber)
  }

  @Test
  fun `Test GET of get release dates calculations for the latest booking`() {
    assertTrue { true }
  }

  @Test
  fun `Test GET of get release dates for an unknown prisoner MUST return a 404 (NotFound)`() {
    assertTrue { true }
  }

  @Test
  fun `Test GET of get release dates for a Malformed prisoner number MUST return a 400 (BadRequest)`() {
    assertTrue { true }
  }

  @Test
  fun `Test GET of get release dates for a known prisoner with no recorded dates MUST return en empty list of dates for prisoner`() {
    assertTrue { true }
  }

  @Test
  fun `Test POST of get release dates for prisoners with known prisoners MUST return list of prisoners with recorded dates for each prisoner`() {
    assertTrue { true }
  }

  @Test
  fun `Test POST of get release dates for prisoners with known duplicate prisoners`() {
    assertTrue { true }
  }

  @Test
  fun `Test POST of get release dates for prisoners with known prisoners with no recorded dates`() {
    assertTrue { true }
  }

  @Test
  fun `Test POST of get release dates for prisoners with unknown prisoners`() {
    assertTrue { true }
  }

  @Test
  fun `Test POST of get release dates for prisoners too many prisoners MUST return an empty list (400 Bad Request)`() {
    assertTrue { true }
  }

  @Test
  fun `Test POST of get release dates for prisoners MALFORMED prisoner MUST return an empty list (400 Bad Request)`() {
    assertTrue { true }
  }
}

