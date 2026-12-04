package it.pagopa.posgw.common.utils

import it.pagopa.posgw.common.utils.LogTracingUtils.Companion.AttributeKeys
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner
import org.springframework.http.ResponseEntity
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import reactor.core.publisher.Mono

class ReactorContextWebFilterLogTests {

    private val autoConfig = AutoConfigurations.of(ReactorContextWebFilterLog::class.java)

    private val reactiveRunner = ReactiveWebApplicationContextRunner().withConfiguration(autoConfig)

    @Test
    fun `filter writes EVENT_ACTION into the reactor context`() {
        val captured = AtomicReference<String?>()
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/sessions/1").build())

        val filter = ReactorContextWebFilterLog().reactorContextWebFilter()
        filter
            .filter(exchange) {
                Mono.deferContextual { ctx ->
                    captured.set(ctx.get<String>(AttributeKeys.EVENT_ACTION.key))
                    Mono.empty()
                }
            }
            .block()

        assertEquals("GET /sessions/1", captured.get())
    }

    private fun contextCorrelationId(header: String?): String? {
        val captured = AtomicReference<String?>()
        val request = MockServerHttpRequest.get("/sessions/1")
        header?.let { request.header(ReactorContextWebFilterLog.CORRELATION_ID_HEADER, it) }

        ReactorContextWebFilterLog()
            .reactorContextWebFilter()
            .filter(MockServerWebExchange.from(request.build())) {
                Mono.deferContextual { ctx ->
                    captured.set(ctx.getOrDefault(AttributeKeys.CORRELATION_ID.key, null))
                    Mono.empty()
                }
            }
            .block()
        return captured.get()
    }

    @Test
    fun `filter writes CORRELATION_ID into the reactor context from a valid header`() {
        val correlationId = UUID.randomUUID().toString()

        assertEquals(correlationId, contextCorrelationId(correlationId))
    }

    @Test
    fun `filter does not write CORRELATION_ID when the header is not a UUID`() {
        assertNull(contextCorrelationId("not-a-uuid"))
    }

    @Test
    fun `filter does not write CORRELATION_ID when the header is missing`() {
        assertNull(contextCorrelationId(null))
    }

    @RestController
    class FailingController {
        @GetMapping("/fail") fun fail(): Mono<String> = Mono.error(IllegalStateException("boom"))
    }

    @RestControllerAdvice
    class MdcCapturingAdvice {
        val correlationId = AtomicReference<String?>()

        @ExceptionHandler(IllegalStateException::class)
        fun handle(e: IllegalStateException): ResponseEntity<String> {
            correlationId.set(MDC.get(AttributeKeys.CORRELATION_ID.key))
            return ResponseEntity.internalServerError().build()
        }
    }

    @Test
    fun `exception handler logs see CORRELATION_ID in the MDC`() {
        ReactorContextWebFilterLog().initMdcMicrometerRegistry()
        val advice = MdcCapturingAdvice()
        val correlationId = UUID.randomUUID().toString()

        WebTestClient.bindToController(FailingController())
            .controllerAdvice(advice)
            .webFilter<WebTestClient.ControllerSpec>(
                ReactorContextWebFilterLog().reactorContextWebFilter())
            .build()
            .get()
            .uri("/fail")
            .header(ReactorContextWebFilterLog.CORRELATION_ID_HEADER, correlationId)
            .exchange()
            .expectStatus()
            .is5xxServerError

        assertEquals(correlationId, advice.correlationId.get())
    }

    @Test
    fun `bean is registered in a reactive web application`() {
        reactiveRunner.run { ctx -> assert(ctx.containsBean("reactorContextWebFilter")) }
    }

    @Test
    fun `bean is not registered when disabled by property`() {
        reactiveRunner.withPropertyValues("posgw.tracing.enabled=false").run { ctx ->
            assert(!ctx.containsBean("reactorContextWebFilter"))
        }
    }
}
