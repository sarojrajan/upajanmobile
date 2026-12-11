package com.example.farmerapplication.api

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Call
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Fixed key required by both PDS Aadhaar APIs. */
private const val PDS_API_KEY = "llp@72931#Yr%"

data class PdsSendOtpRequest(
    @SerializedName("key") val key: String = PDS_API_KEY,
    @SerializedName("aadhaarval") val aadhaarValue: String
)

data class PdsVerifyOtpRequest(
    @SerializedName("key") val key: String = PDS_API_KEY,
    @SerializedName("aadhaarval") val aadhaarValue: String,
    @SerializedName("otpval") val otpValue: String,
    @SerializedName("txnval") val txnValue: String
)

/** Common response of both APIs. "txn" is returned only by Send OTP. */
data class PdsOtpResponse(
    @SerializedName("message") val message: String? = null,
    @SerializedName("status") val status: Int? = null,
    @SerializedName("validFlag") val validFlag: Int? = null,
    @SerializedName("invalidFlag") val invalidFlag: Int? = null,
    @SerializedName("reportFlag") val reportFlag: Int? = null,
    @SerializedName("memberFlag") val memberFlag: Int? = null,
    @SerializedName("commFlag") val commFlag: Int? = null,
    @SerializedName("txn") val txn: String? = null
)

interface PdsAadhaarService {

    @POST("getAadhaarOtpAllUrl")
    fun sendOtp(@Body request: PdsSendOtpRequest): Call<PdsOtpResponse>

    @POST("verifyAadhaarOtpAllUrl")
    fun verifyOtp(@Body request: PdsVerifyOtpRequest): Call<PdsOtpResponse>
}

/**
 * Separate client for the PDS server, so that the headers or interceptors of
 * your own backend are never sent to it. No body logging, to keep Aadhaar private.
 */
object PdsAadhaarClient {

    private const val BASE_URL =
        "https://foodservices.jharkhand.gov.in/PdsBeneficiaryDataNEWDELHI2/pds/pds/"

    // WARNING: Disables SSL certificate + hostname verification, so Aadhaar numbers
    // and OTPs can be intercepted. Set to false before releasing the app.
    private const val ALLOW_INSECURE_SSL = true

    /** Trust manager that accepts every certificate (unsafe). */
    private val trustAllManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    /** Applies the "trust everything" SSL settings to an existing builder. */
    private fun OkHttpClient.Builder.applyUnsafeSsl(): OkHttpClient.Builder {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustAllManager), SecureRandom())
        return this
            .sslSocketFactory(sslContext.socketFactory, trustAllManager)
            .hostnameVerifier { _, _ -> true }
    }

    // Lazy, so that trustAllManager is initialised before it is used.
    private val okHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .apply { if (ALLOW_INSECURE_SSL) applyUnsafeSsl() }
            .build()
    }

    val service: PdsAadhaarService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(PdsAadhaarService::class.java)
    }
}