package com.example.sklad

import okhttp3.Credentials
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

data class OrderShort(
    val id: String, val number: String, val date: String,
    val supplier: String?, val warehouse: String?
)

data class OrderLine(
    val nomenclatureId: String, val characteristicId: String,
    val name: String, val sku: String?, val quantity: Double,
    val barcodes: List<String>
)

data class OrderDetail(
    val id: String, val number: String,
    val supplier: String?, val warehouse: String?,
    val lines: List<OrderLine>
)

data class BarcodeResult(
    val nomenclatureId: String, val characteristicId: String,
    val name: String, val sku: String?
)

data class ReceiptLine(val nomenclatureId: String, val characteristicId: String, val quantity: Double)
data class ReceiptRequest(val orderId: String, val lines: List<ReceiptLine>)
data class OutsideLine(val key: String, val quantity: Double)
data class ReceiptResponse(val documentId: String, val number: String, val outsideOrder: List<OutsideLine>?)

data class PickRequest(val orderId: String, val number: String, val lines: List<ReceiptLine>)
data class PickResponse(val saved: Boolean)

interface SkladApi {
    // Сборка по реализациям товаров и услуг
    @GET("sales") suspend fun sales(): List<OrderShort>
    @GET("sale/{id}") suspend fun sale(@Path("id") id: String): OrderDetail
    @POST("pick") suspend fun sendPick(@Body request: PickRequest): PickResponse

    // Приёмка по заказам поставщикам
    @GET("documents") suspend fun orders(): List<OrderShort>
    @GET("document/{id}") suspend fun order(@Path("id") id: String): OrderDetail
    @GET("barcode/{code}") suspend fun barcode(@Path("code") code: String): BarcodeResult
    @POST("receipt") suspend fun sendReceipt(@Body request: ReceiptRequest): ReceiptResponse
}

object ApiFactory {
    /** baseUrl — адрес публикации базы, например http://192.168.1.10/ut */
    fun create(baseUrl: String, user: String, password: String): SkladApi {
        val url = baseUrl.trim().trimEnd('/') + "/hs/sklad/"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("Authorization", Credentials.basic(user, password, Charsets.UTF_8))
                        .build()
                )
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .baseUrl(url)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(SkladApi::class.java)
    }
}
