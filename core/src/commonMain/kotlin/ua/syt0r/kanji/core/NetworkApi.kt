package ua.syt0r.kanji.core

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ua.syt0r.kanji.core.logger.Logger

interface NetworkApi {

    suspend fun postFeedback(data: FeedbackApiData): Result<Unit>
    suspend fun postDonationPurchase(data: DonationPurchaseApiData): Result<Unit>
    suspend fun getDonations(): Result<List<ApiDonation>>

}

data class HttpResponseException(
    val statusCode: HttpStatusCode,
    override val message: String?
) : Throwable()

data class FeedbackApiData(
    val topic: String,
    val message: String,
    val userData: JsonObject
)

data class DonationPurchaseApiData(
    val email: String,
    val message: String,
    val purchasesJson: List<String>
)

@Serializable
data class ApiDonation(
    val time: Long,
    val amountJpy: Float
)

class DefaultNetworkApi(
    private val httpClient: HttpClient,
    private val json: Json
) : NetworkApi {

    override suspend fun postFeedback(data: FeedbackApiData) = safeRequestUnit {
        val requestBody = JsonObject(
            mapOf(
                "topic" to JsonPrimitive(data.topic),
                "text" to JsonPrimitive(data.message),
                "user" to data.userData
            )
        )

        httpClient.post(FEEDBACK_URL) {
            contentType(ContentType.Application.Json)
            setBody(requestBody.toString())
        }
    }

    override suspend fun postDonationPurchase(data: DonationPurchaseApiData) = safeRequestUnit {
        val requestBody = JsonObject(
            mapOf(
                "email" to JsonPrimitive(data.email),
                "message" to JsonPrimitive(data.message),
                "paymentsJson" to JsonArray(
                    content = data.purchasesJson.map { JsonPrimitive(it) }
                )
            )
        )

        httpClient.post(SPONSOR_URL) {
            contentType(ContentType.Application.Json)
            setBody(requestBody.toString())
        }
    }

    override suspend fun getDonations(): Result<List<ApiDonation>> {
        return safeRequest { httpClient.get(DONATIONS_URL) }
            .mapCatching { json.decodeFromString(it.bodyAsText()) }
    }

    private suspend fun safeRequest(
        block: suspend () -> HttpResponse
    ): Result<HttpResponse> {
        return runCatching {
            val response = block()
            if (response.status != HttpStatusCode.OK) {
                val message = response.bodyAsText()
                    .takeIf { it.isNotEmpty() }
                    ?: response.status.run { "$value $description" }
                Logger.d("Network request failed, status[${response.status}], message[$message]")
                throw HttpResponseException(
                    statusCode = response.status,
                    message = message
                )
            }
            response
        }
    }

    private suspend fun safeRequestUnit(
        block: suspend () -> HttpResponse
    ): Result<Unit> {
        return safeRequest(block).mapCatching {}
    }

    private companion object {

        const val BASE = "https://kanji-dojo.com/api/v2"

        const val FEEDBACK_URL = "$BASE/feedback"
        const val SPONSOR_URL = "$BASE/sponsor"
        const val DONATIONS_URL = "$BASE/donations"

    }

}
