package it.pagopa.posgw.common.client

import it.pagopa.ecommerce.commons.generated.nodeforwarder.v1.api.ProxyApi
import it.pagopa.posgw.common.exceptions.NodeForwarderClientException
import java.net.URI
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import reactor.core.publisher.Mono
import reactor.test.StepVerifier

class NodeForwarderClientTests {

    data class TestRequest(val name: String)

    data class TestResponse(val result: String)

    class UnserializableRequest {
        val broken: String
            get() = throw IllegalStateException("cannot serialize")
    }

    private val proxyApi: ProxyApi = mock()

    private val client = NodeForwarderClient<TestRequest, TestResponse>(proxyApi)

    private val requestId = "request-id"

    private val payload = """{"name":"foo"}"""

    @Test
    fun `proxyRequest forwards request and returns parsed body with request id header`() {
        val headers =
            HttpHeaders().apply { add(NodeForwarderClient.REQUEST_ID_HEADER_VALUE, "resp-id") }
        whenever(proxyApi.forwardWithHttpInfo("host.it", 8080, "/path", requestId, payload))
            .thenReturn(Mono.just(ResponseEntity.ok().headers(headers).body("""{"result":"ok"}""")))

        StepVerifier.create(
                client.proxyRequest(
                    TestRequest("foo"),
                    URI("https://host.it:8080/path"),
                    requestId,
                    TestResponse::class.java))
            .expectNext(NodeForwarderClient.NodeForwarderResponse(TestResponse("ok"), "resp-id"))
            .verifyComplete()
    }

    @Test
    fun `proxyRequest uses port 443 when uri has no port and null request id when header missing`() {
        whenever(proxyApi.forwardWithHttpInfo("host.it", 443, "/path", requestId, payload))
            .thenReturn(Mono.just(ResponseEntity.ok("""{"result":"ok"}""")))

        StepVerifier.create(
                client.proxyRequest(
                    TestRequest("foo"),
                    URI("https://host.it/path"),
                    requestId,
                    TestResponse::class.java))
            .assertNext {
                assertEquals(TestResponse("ok"), it.body)
                assertNull(it.requestId)
            }
            .verifyComplete()
        verify(proxyApi)
            .forwardWithHttpInfo(eq("host.it"), eq(443), eq("/path"), eq(requestId), eq(payload))
    }

    @Test
    fun `proxyRequest maps communication errors to NodeForwarderClientException`() {
        val cause = RuntimeException("boom")
        whenever(proxyApi.forwardWithHttpInfo("host.it", 443, "/path", requestId, payload))
            .thenReturn(Mono.error(cause))

        StepVerifier.create(
                client.proxyRequest(
                    TestRequest("foo"),
                    URI("https://host.it/path"),
                    requestId,
                    TestResponse::class.java))
            .expectErrorSatisfies {
                assertInstanceOf(NodeForwarderClientException::class.java, it)
                assertEquals("Error communicating with Node Forwarder", it.message)
                assertEquals(cause, it.cause)
            }
            .verify()
    }

    @Test
    fun `proxyRequest returns error when response body cannot be deserialized`() {
        whenever(proxyApi.forwardWithHttpInfo("host.it", 443, "/path", requestId, payload))
            .thenReturn(Mono.just(ResponseEntity.ok("""{"unknown":"field"}""")))

        StepVerifier.create(
                client.proxyRequest(
                    TestRequest("foo"),
                    URI("https://host.it/path"),
                    requestId,
                    TestResponse::class.java))
            .expectErrorSatisfies {
                assertInstanceOf(NodeForwarderClientException::class.java, it)
                assertEquals("Error deserializing body", it.message)
            }
            .verify()
    }

    @Test
    fun `proxyRequest returns error when request cannot be serialized`() {
        val badClient = NodeForwarderClient<UnserializableRequest, TestResponse>(proxyApi)

        StepVerifier.create(
                badClient.proxyRequest(
                    UnserializableRequest(),
                    URI("https://host.it/path"),
                    requestId,
                    TestResponse::class.java))
            .expectErrorSatisfies {
                assertInstanceOf(NodeForwarderClientException::class.java, it)
                assertEquals("Error serializing request", it.message)
            }
            .verify()
    }

    @Test
    fun `secondary constructor builds a working api client using api key and backend url`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader(NodeForwarderClient.REQUEST_ID_HEADER_VALUE, "resp-id")
                    .body("""{"result":"ok"}""")
                    .build())
            server.start()

            val createdClient =
                NodeForwarderClient<TestRequest, TestResponse>(
                    "my-api-key", server.url("/").toString().trimEnd('/'), 5000, 5000)

            StepVerifier.create(
                    createdClient.proxyRequest(
                        TestRequest("foo"),
                        URI("https://host.it/path"),
                        requestId,
                        TestResponse::class.java))
                .expectNext(
                    NodeForwarderClient.NodeForwarderResponse(TestResponse("ok"), "resp-id"))
                .verifyComplete()

            val recordedRequest = server.takeRequest()
            assertEquals(
                "my-api-key",
                recordedRequest.headers[NodeForwarderClient.API_KEY_REQUEST_HEADER_KEY])
            assertEquals(requestId, recordedRequest.headers["X-Request-Id"])
        }
    }
}
