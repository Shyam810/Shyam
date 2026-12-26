package com.example.data.remote

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String = "ok",
    val service: String = "ShyamPrint API",
    val timestamp: String = ""
)

@JsonClass(generateAdapter = true)
data class AuthRequest(
    val email: String,
    val password: String,
    val name: String? = null,
    val shopName: String? = null
)

@JsonClass(generateAdapter = true)
data class AuthResponse(
    val token: String,
    val owner: OwnerDto,
    val shop: ShopDto? = null
)

@JsonClass(generateAdapter = true)
data class OwnerDto(
    val id: String,
    val name: String,
    val email: String,
    val role: String
)

@JsonClass(generateAdapter = true)
data class ShopDto(
    val shopId: String,
    val name: String,
    val address: String = "",
    val phone: String = ""
)

@JsonClass(generateAdapter = true)
data class CreateShopRequest(
    val name: String,
    val address: String = "",
    val phone: String = ""
)

@JsonClass(generateAdapter = true)
data class OrderDto(
    val orderId: String,
    val shopId: String,
    val customerName: String,
    val customerPhone: String,
    val documentName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val fileSha256: String,
    val totalDocumentPages: Int,
    val copies: Int,
    val quantity: Int,
    val pageSelectionMode: String,
    val customPageRange: String = "",
    val colorMode: String,
    val paperSize: String,
    val duplexMode: String,
    val orientation: String,
    val specialInstructions: String = "",
    val estimatedAmount: Double,
    val status: String,
    val rejectionReason: String = "",
    val approvedBy: String = "",
    val approvedAt: Long? = null,
    val printedAt: Long? = null,
    val completedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@JsonClass(generateAdapter = true)
data class OrdersListResponse(
    val orders: List<OrderDto> = emptyList(),
    val pendingCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class RejectRequest(
    val reason: String
)

@JsonClass(generateAdapter = true)
data class StatusUpdateRequest(
    val status: String
)

@JsonClass(generateAdapter = true)
data class PrintPayloadResponse(
    val orderId: String,
    val status: String,
    val approvedBy: String,
    val downloadUrl: String,
    val printable: Boolean
)

interface ShyamPrintApiService {

    @GET("api/health")
    suspend fun healthCheck(): Response<HealthResponse>

    @POST("api/auth/register-owner")
    suspend fun registerOwner(@Body request: AuthRequest): Response<AuthResponse>

    @POST("api/auth/login")
    suspend fun loginOwner(@Body request: AuthRequest): Response<AuthResponse>

    @GET("api/shops")
    suspend fun listShops(@Header("Authorization") bearer: String): Response<List<ShopDto>>

    @POST("api/shops")
    suspend fun createShop(
        @Header("Authorization") bearer: String,
        @Body request: CreateShopRequest
    ): Response<ShopDto>

    @GET("api/orders")
    suspend fun listOrders(
        @Header("Authorization") bearer: String,
        @Query("shopId") shopId: String? = null,
        @Query("status") status: String? = null,
        @Query("q") query: String? = null
    ): Response<OrdersListResponse>

    @Multipart
    @POST("api/orders")
    suspend fun submitCustomerOrder(
        @Part file: MultipartBody.Part,
        @Part("shopId") shopId: RequestBody,
        @Part("customerName") customerName: RequestBody,
        @Part("customerPhone") customerPhone: RequestBody,
        @Part("copies") copies: RequestBody,
        @Part("quantity") quantity: RequestBody,
        @Part("pageSelectionMode") pageSelectionMode: RequestBody,
        @Part("customPageRange") customPageRange: RequestBody,
        @Part("colorMode") colorMode: RequestBody,
        @Part("paperSize") paperSize: RequestBody,
        @Part("duplexMode") duplexMode: RequestBody,
        @Part("orientation") orientation: RequestBody,
        @Part("specialInstructions") specialInstructions: RequestBody
    ): Response<OrderDto>

    @POST("api/orders/{orderId}/approve")
    suspend fun approveOrder(
        @Header("Authorization") bearer: String,
        @Path("orderId") orderId: String
    ): Response<OrderDto>

    @POST("api/orders/{orderId}/reject")
    suspend fun rejectOrder(
        @Header("Authorization") bearer: String,
        @Path("orderId") orderId: String,
        @Body body: RejectRequest
    ): Response<OrderDto>

    @POST("api/orders/{orderId}/status")
    suspend fun updateOrderStatus(
        @Header("Authorization") bearer: String,
        @Path("orderId") orderId: String,
        @Body body: StatusUpdateRequest
    ): Response<OrderDto>

    @GET("api/orders/{orderId}/print-payload")
    suspend fun getPrintPayload(
        @Header("Authorization") bearer: String,
        @Path("orderId") orderId: String
    ): Response<PrintPayloadResponse>

    @Streaming
    @GET("api/orders/{orderId}/document")
    suspend fun downloadDocument(
        @Header("Authorization") bearer: String,
        @Path("orderId") orderId: String
    ): Response<ResponseBody>

    companion object {
        fun create(baseUrl: String): ShyamPrintApiService {
            val normalized = baseUrl.trim().trimEnd('/') + "/"
            val moshi = Moshi.Builder()
                .add(KotlinJsonAdapterFactory())
                .build()
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }
            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .addInterceptor(logging)
                .build()
            return Retrofit.Builder()
                .baseUrl(normalized)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(ShyamPrintApiService::class.java)
        }
    }
}
