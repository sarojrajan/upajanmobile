package com.example.farmerapplication.api

import com.google.gson.GsonBuilder
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import okio.Buffer
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object RetrofitClient {
    //private const val BASE_URL = "https://180zp95b-44302.inc1.devtunnels.ms/"
    private const val BASE_URL = "https://uparjan.jharkhand.gov.in/"

    // WARNING: Disables SSL certificate + hostname verification for ALL API calls.
    // Set to false (or tie it to BuildConfig.DEBUG) before releasing the app.
    //
    private const val ALLOW_INSECURE_SSL = true

    private val gson by lazy {
        GsonBuilder().setLenient().create()
    }

    private val loggingInterceptor by lazy {
        HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }
    }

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

    private val okHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()

                val originalBody = original.body
                val newBuilder = original.newBuilder()
                    .header("Accept", "application/json; charset=utf-8")
                    .header("Accept-Charset", "utf-8")
                    .header("X-Tunnel-Skip-Anti-Phishing-Page", "true")

                if (originalBody != null) {
                    val utf8MediaType = "application/json; charset=utf-8".toMediaType()
                    val bodyBytes = Buffer().also { originalBody.writeTo(it) }.readByteArray()
                    val utf8Body = bodyBytes.toRequestBody(utf8MediaType)
                    newBuilder
                        .method(original.method, utf8Body)
                        .header("Content-Type", "application/json; charset=utf-8")
                }

                val response = chain.proceed(newBuilder.build())

                // --- Force UTF-8 on the RESPONSE (this is the actual fix) ---
                val responseBody = response.body
                if (responseBody != null) {
                    val utf8MediaType = "application/json; charset=utf-8".toMediaType()
                    val rawBytes = responseBody.bytes()
                    response.newBuilder()
                        .body(rawBytes.toResponseBody(utf8MediaType))
                        .build()
                } else {
                    response
                }
            }
            .addInterceptor(loggingInterceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .apply { if (ALLOW_INSECURE_SSL) applyUnsafeSsl() }
            .build()
    }

    val apiService: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(ApiService::class.java)
    }
}