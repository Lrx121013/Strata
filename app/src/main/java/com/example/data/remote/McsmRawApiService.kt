package com.example.data.remote

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.QueryMap
import retrofit2.http.Streaming
import retrofit2.http.Url

/**
 * Dynamic Retrofit service where all paths are resolved by McsmVersionAdapter.
 * Never hardcodes panel API paths directly inside repositories or ViewModels.
 */
interface McsmRawApiService {

    @GET
    suspend fun get(
        @Url relativePath: String,
        @QueryMap query: Map<String, String> = emptyMap()
    ): Response<ResponseBody>

    @POST
    suspend fun post(
        @Url relativePath: String,
        @QueryMap query: Map<String, String> = emptyMap(),
        @Body body: RequestBody? = null
    ): Response<ResponseBody>

    @PUT
    suspend fun put(
        @Url relativePath: String,
        @QueryMap query: Map<String, String> = emptyMap(),
        @Body body: RequestBody? = null
    ): Response<ResponseBody>

    @DELETE
    suspend fun delete(
        @Url relativePath: String,
        @QueryMap query: Map<String, String> = emptyMap()
    ): Response<ResponseBody>

    @HTTP(method = "DELETE", hasBody = true)
    suspend fun deleteWithBody(
        @Url relativePath: String,
        @QueryMap query: Map<String, String> = emptyMap(),
        @Body body: RequestBody
    ): Response<ResponseBody>

    @Multipart
    @POST
    suspend fun uploadMultipart(
        @Url url: String,
        @QueryMap query: Map<String, String> = emptyMap(),
        @Part file: MultipartBody.Part
    ): Response<ResponseBody>

    @Streaming
    @GET
    suspend fun downloadStreaming(
        @Url url: String,
        @QueryMap query: Map<String, String> = emptyMap()
    ): Response<ResponseBody>
}
