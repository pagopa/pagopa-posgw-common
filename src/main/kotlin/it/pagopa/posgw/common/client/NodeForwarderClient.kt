package it.pagopa.posgw.common.client

import io.netty.channel.ChannelOption
import io.netty.handler.timeout.ReadTimeoutHandler
import it.pagopa.ecommerce.commons.generated.nodeforwarder.v1.api.ProxyApi
import it.pagopa.ecommerce.commons.generated.nodeforwarder.v1.client.ApiClient
import it.pagopa.posgw.common.exceptions.NodeForwarderClientException
import java.net.URI
import java.util.concurrent.TimeUnit
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import reactor.core.publisher.Mono
import reactor.netty.http.client.HttpClient
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinFeature
import tools.jackson.module.kotlin.kotlinModule

/**
 * Node forwarder api client implementation
 *
 * @param T the request to proxy POJO class type
 * @param R the expected body POJO class type
 * @see ProxyApi
 */
class NodeForwarderClient<T, R>(private val proxyApiClient: ProxyApi) {

    companion object {
        const val API_KEY_REQUEST_HEADER_KEY = "Ocp-Apim-Subscription-Key"
        const val REQUEST_ID_HEADER_NAME = "X-Request-Id"
        const val DEFAULT_HTTPS_PORT = 443
        private val objectMapper: JsonMapper =
            JsonMapper.builder()
                .addModule(
                    kotlinModule {
                        enable(KotlinFeature.StrictNullChecks)
                    })
                .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                .build()

        /**
         * Build a new ProxyApi that will be used to perform api calls to be forwarded
         *
         * @return the initialized api client instance
         */
        private fun initializeClient(
            apiKey: String,
            backendUrl: String,
            readTimeout: Int,
            connectTimeout: Int
        ): ProxyApi {
            val httpClient =
                HttpClient.create()
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeout)
                    .doOnConnected { conn ->
                        conn.addHandlerLast(
                            ReadTimeoutHandler(readTimeout.toLong(), TimeUnit.MILLISECONDS))
                    }

            val webClient =
                ApiClient.buildWebClientBuilder()
                    .baseUrl(backendUrl)
                    .clientConnector(ReactorClientHttpConnector(httpClient))
                    .defaultHeader(API_KEY_REQUEST_HEADER_KEY, apiKey)
                    .build()

            val apiClient = ApiClient(webClient).setBasePath(backendUrl)

            apiClient.setApiKey(apiKey)

            return ProxyApi(apiClient)
        }
    }

    data class NodeForwarderResponse<B>(val body: B, val requestId: String?)

    constructor(
        apiKey: String,
        backendUrl: String,
        readTimeout: Int,
        connectTimeout: Int
    ) : this(initializeClient(apiKey, backendUrl, readTimeout, connectTimeout))

    /**
     * Proxy the input request to the proxyTo destination
     *
     * @param request the request to proxy
     * @param proxyTo the destination URL where proxy request to
     * @param requestId an optional request id that
     * @param responseClass the response class
     * @return the parsed response body or a Mono error with causing error code
     */
    fun proxyRequest(
        request: T,
        proxyTo: URI,
        requestId: String,
        responseClass: Class<R>
    ): Mono<NodeForwarderResponse<R>> {
        val requestPayload: String =
            try {
                objectMapper.writeValueAsString(request)
            } catch (e: JacksonException) {
                return Mono.error(NodeForwarderClientException("Error serializing request", e))
            }

        val hostName = proxyTo.host
        val uriPort = proxyTo.port
        val port = if (uriPort == -1) DEFAULT_HTTPS_PORT else uriPort
        val path = proxyTo.path

        return proxyApiClient
            .forwardWithHttpInfo(hostName, port, path, requestId, requestPayload)
            .onErrorMap { e ->
                NodeForwarderClientException("Error communicating with Node Forwarder", e)
            }
            .flatMap { response ->
                Mono.fromCallable {
                        NodeForwarderResponse(
                            objectMapper.readValue(response.body, responseClass),
                            response.headers[REQUEST_ID_HEADER_NAME]?.firstOrNull())
                    }
                    .onErrorMap { e ->
                        NodeForwarderClientException("Error deserializing body", e)
                    }
            }
    }
}
