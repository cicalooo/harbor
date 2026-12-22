package com.harbor.tv.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** A point in Beacon's record history. A new epoch means its database was recreated. */
@Serializable
data class SyncState(val epoch: String = "", val rev: Long = 0L)

/** The server answers, but is not a Beacon that can sync. */
class SyncUnsupportedException : IOException("This server cannot sync. Beacon 0.9 or newer is needed.")

/** Another TV wrote first: pull again. */
class SyncConflictException : IOException("Another TV synced first")

class BeaconSyncClient(private val http: OkHttpClient) {

    @Serializable
    private data class Record(val kind: String, val key: String, val value: JsonElement = JsonNull, val rev: Long = 0L)

    @Serializable
    private data class Pull(val epoch: String, val rev: Long, val more: Boolean = false, val records: List<Record> = emptyList())

    @Serializable
    private data class Push(val epoch: String, val rev: Long, val records: List<Record>)

    /** Everything written after [since], plus the state it brings this TV to. */
    suspend fun pull(baseUrl: String, since: Long): Pair<SyncState, Map<SyncKey, JsonElement>> {
        val records = LinkedHashMap<SyncKey, JsonElement>()
        var from = since
        while (true) {
            val text = call(Request.Builder().url("${endpoint(baseUrl)}?since=$from"))
            // Another DLNA server may answer any path with a web page
            val page = runCatching { syncJson.decodeFromString<Pull>(text) }.getOrElse { throw SyncUnsupportedException() }
            page.records.forEach { records[SyncKey(it.kind, it.key)] = it.value }
            if (!page.more || page.records.isEmpty()) return SyncState(page.epoch, page.rev) to records
            from = page.records.last().rev
        }
    }

    /** Stores [values] if nothing changed since [from]; a null value is a deletion. */
    suspend fun push(baseUrl: String, from: SyncState, values: Map<SyncKey, String?>): SyncState {
        val body = Push(
            epoch = from.epoch,
            rev = from.rev,
            records = values.map { (k, v) -> Record(k.kind, k.key, v?.let(syncJson::parseToJsonElement) ?: JsonNull) },
        )
        val request = Request.Builder()
            .url(endpoint(baseUrl))
            .post(syncJson.encodeToString(body).toRequestBody("application/json".toMediaType()))
        return syncJson.decodeFromString(call(request))
    }

    private fun endpoint(baseUrl: String) = "${baseUrl.trimEnd('/')}/admin/api/sync"

    private suspend fun call(request: Request.Builder): String = withContext(Dispatchers.IO) {
        http.newCall(request.build()).execute().use { response ->
            val text = response.body.string()
            when {
                response.code == 409 -> throw SyncConflictException()
                response.code == 404 || response.code == 405 -> throw SyncUnsupportedException()
                !response.isSuccessful -> throw IOException("Beacon answered ${response.code}")
                else -> text
            }
        }
    }
}
