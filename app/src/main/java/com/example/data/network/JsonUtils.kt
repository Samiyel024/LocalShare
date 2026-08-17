package com.example.data.network

import com.example.data.model.HelloMessage
import com.example.data.model.HelloResponse
import com.example.data.model.PairRequestMessage
import com.example.data.model.PairResponseMessage
import com.example.data.model.TransferOfferMessage
import com.example.data.model.TransferOfferResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

object JsonUtils {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    val helloAdapter = moshi.adapter(HelloMessage::class.java)
    val helloResponseAdapter = moshi.adapter(HelloResponse::class.java)
    val pairRequestAdapter = moshi.adapter(PairRequestMessage::class.java)
    val pairResponseAdapter = moshi.adapter(PairResponseMessage::class.java)
    val transferOfferAdapter = moshi.adapter(TransferOfferMessage::class.java)
    val transferOfferResponseAdapter = moshi.adapter(TransferOfferResponse::class.java)

    inline fun <reified T> fromJson(json: String, adapter: com.squareup.moshi.JsonAdapter<T>): T? {
        return try {
            adapter.fromJson(json)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    inline fun <reified T> toJson(value: T, adapter: com.squareup.moshi.JsonAdapter<T>): String {
        return adapter.toJson(value)
    }
}
