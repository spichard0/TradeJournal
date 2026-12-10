package com.saul.tradejournal

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID

/**
 * MetaTrader 5 no ofrece una API pública para apps de terceros, así que la conexión
 * se hace a través de MetaApi (metaapi.cloud): un servicio que abre tu cuenta MT5 en
 * la nube con la contraseña de INVERSOR (solo lectura: no puede operar) y devuelve
 * el historial de operaciones por internet.
 */
data class Mt5Config(
    val token: String = "",
    val login: String = "",
    val server: String = "",
    val accountId: String = "",
    val region: String = "",
    val lastSyncMillis: Long = 0L,
    val undeployAfterSync: Boolean = true,
)

class Mt5Store(context: Context) {
    private val prefs = runCatching {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "mt5_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse { context.getSharedPreferences("mt5_plain", Context.MODE_PRIVATE) }

    fun load() = Mt5Config(
        token = prefs.getString("token", "") ?: "",
        login = prefs.getString("login", "") ?: "",
        server = prefs.getString("server", "") ?: "",
        accountId = prefs.getString("accountId", "") ?: "",
        region = prefs.getString("region", "") ?: "",
        lastSyncMillis = prefs.getLong("lastSync", 0L),
        undeployAfterSync = prefs.getBoolean("undeploy", true),
    )

    fun save(c: Mt5Config) {
        prefs.edit()
            .putString("token", c.token).putString("login", c.login).putString("server", c.server)
            .putString("accountId", c.accountId).putString("region", c.region)
            .putLong("lastSync", c.lastSyncMillis).putBoolean("undeploy", c.undeployAfterSync)
            .apply()
    }

    fun clear() = prefs.edit().clear().apply()
}

class Mt5Exception(message: String) : Exception(message)

class MetaApiClient(private val token: String) {
    private val provisioning = "https://mt-provisioning-api-v1.agiliumtrade.agiliumtrade.ai"
    private fun clientBase(region: String) = "https://mt-client-api-v1.${region.ifBlank { "new-york" }}.agiliumtrade.ai"

    private data class Resp(val code: Int, val body: String, val retryAfter: Int?)

    private suspend fun call(method: String, url: String, body: JSONObject? = null, txId: String? = null): Resp =
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = 90_000
                setRequestProperty("auth-token", token)
                setRequestProperty("Accept", "application/json")
                if (txId != null) setRequestProperty("transaction-id", txId)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            try {
                if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                Resp(code, text, conn.getHeaderField("Retry-After")?.toIntOrNull())
            } catch (e: java.io.IOException) {
                throw Mt5Exception("Sin conexión con el servidor. Revisa tu internet. (${e.localizedMessage})")
            } finally {
                conn.disconnect()
            }
        }

    private fun errorOf(r: Resp): Mt5Exception {
        val msg = runCatching { JSONObject(r.body).optString("message") }.getOrNull().orEmpty()
        return Mt5Exception(when (r.code) {
            401 -> "El token de MetaApi no es válido o expiró."
            403 -> "MetaApi rechazó la petición (permisos del token o límite del plan). $msg"
            404 -> "La cuenta no existe en MetaApi. Vuelve a conectarla. $msg"
            else -> "Error ${r.code} de MetaApi. $msg"
        }.trim())
    }

    /** Busca la cuenta en MetaApi; si no existe la crea con la contraseña de inversor. Devuelve el id. */
    suspend fun findOrCreateAccount(login: String, password: String, server: String, onStatus: (String) -> Unit): String {
        onStatus("Buscando la cuenta en MetaApi…")
        val list = call("GET", "$provisioning/users/current/accounts?query=${URLEncoder.encode(login, "UTF-8")}")
        if (list.code == 401) throw errorOf(list)
        if (list.code in 200..299) {
            val arr = runCatching { JSONArray(list.body) }.getOrElse {
                JSONObject(list.body).optJSONArray("items") ?: JSONArray()
            }
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                if (a.optString("login") == login && a.optString("server").equals(server, ignoreCase = true)) {
                    val id = a.optString("_id").ifBlank { a.optString("id") }
                    // Actualiza la contraseña por si cambió
                    call("PUT", "$provisioning/users/current/accounts/$id",
                        JSONObject().put("password", password).put("name", a.optString("name", "TradeJournal $login")).put("server", server))
                    return id
                }
            }
        }
        onStatus("Registrando la cuenta $login en MetaApi…")
        val body = JSONObject()
            .put("name", "TradeJournal $login")
            .put("type", "cloud-g2")
            .put("login", login)
            .put("password", password)
            .put("server", server)
            .put("platform", "mt5")
            .put("magic", 0)
        val tx = UUID.randomUUID().toString().replace("-", "")
        repeat(30) {
            val r = call("POST", "$provisioning/users/current/accounts", body, tx)
            when {
                r.code in 200..201 -> return JSONObject(r.body).getString("id")
                r.code == 202 -> {
                    onStatus("MetaApi está detectando la configuración del bróker…")
                    delay(((r.retryAfter ?: 10).coerceIn(3, 60)) * 1000L)
                }
                r.code == 400 && r.body.contains("server", ignoreCase = true) ->
                    throw Mt5Exception("Servidor no encontrado. Escríbelo exactamente como aparece en MT5 (ej. Exness-MT5Real8).")
                else -> throw errorOf(r)
            }
        }
        throw Mt5Exception("MetaApi tardó demasiado en registrar la cuenta. Intenta de nuevo en unos minutos.")
    }

    /** Enciende el servidor de la cuenta y espera a que conecte con el bróker. Devuelve la región. */
    suspend fun deployAndWait(accountId: String, onStatus: (String) -> Unit): String {
        var deployRequested = false
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 6 * 60_000) {
            val r = call("GET", "$provisioning/users/current/accounts/$accountId")
            if (r.code !in 200..299) throw errorOf(r)
            val a = JSONObject(r.body)
            val state = a.optString("state")
            val conn = a.optString("connectionStatus")
            val region = a.optString("region", "new-york")
            when {
                state == "DEPLOYED" && conn == "CONNECTED" -> return region
                state == "DEPLOYED" && conn == "DISCONNECTED_FROM_BROKER" &&
                    System.currentTimeMillis() - start > 90_000 ->
                    throw Mt5Exception("No se pudo entrar a MT5: revisa el número de cuenta, la contraseña de inversor y el servidor.")
                state == "UNDEPLOYED" || state == "DRAFT" -> if (!deployRequested) {
                    onStatus("Encendiendo el servidor de la cuenta…")
                    call("POST", "$provisioning/users/current/accounts/$accountId/deploy")
                    deployRequested = true
                }
                else -> onStatus("Conectando con el bróker… (${state.lowercase()} / ${conn.lowercase()})")
            }
            delay(5_000)
        }
        throw Mt5Exception("La conexión con el bróker está tardando demasiado. Intenta de nuevo.")
    }

    suspend fun undeploy(accountId: String) {
        runCatching { call("POST", "$provisioning/users/current/accounts/$accountId/undeploy") }
    }

    suspend fun removeAccount(accountId: String) {
        runCatching { call("DELETE", "$provisioning/users/current/accounts/$accountId") }
    }

    /**
     * Descarga los "deals" y los agrupa por posición: cada posición cerrada se convierte
     * en una operación con su ganancia neta (profit + comisión + swap).
     */
    suspend fun fetchHistory(accountId: String, region: String, login: String, fromMillis: Long, onStatus: (String) -> Unit): kotlin.Pair<List<Trade>, List<Movement>> {
        // Se piden 10 días extra para incluir la comisión de entrada de posiciones abiertas antes del rango
        val from = Instant.ofEpochMilli(fromMillis - 10L * 86_400_000L).toString()
        val to = Instant.ofEpochMilli(System.currentTimeMillis() + 86_400_000L).toString()
        val deals = mutableListOf<JSONObject>()
        var offset = 0
        while (true) {
            onStatus("Descargando historial… (${deals.size} movimientos)")
            var r = call("GET", "${clientBase(region)}/users/current/accounts/$accountId/history-deals/time/$from/$to?offset=$offset&limit=1000")
            var tries = 0
            while (r.code == 202 || (r.code == 409 && tries < 10)) { // aún sincronizando
                delay(((r.retryAfter ?: 5).coerceIn(2, 30)) * 1000L); tries++
                r = call("GET", "${clientBase(region)}/users/current/accounts/$accountId/history-deals/time/$from/$to?offset=$offset&limit=1000")
                if (tries > 20) break
            }
            if (r.code !in 200..299) throw errorOf(r)
            val arr = runCatching { JSONArray(r.body) }.getOrElse { JSONObject(r.body).optJSONArray("deals") ?: JSONArray() }
            for (i in 0 until arr.length()) deals += arr.getJSONObject(i)
            if (arr.length() < 1000) break
            offset += 1000
        }

        val byPosition = deals
            .filter { it.optString("type").let { t -> t == "DEAL_TYPE_BUY" || t == "DEAL_TYPE_SELL" } }
            .groupBy { it.optString("positionId").ifBlank { it.optString("id") } }

        // Depósitos y retiros de la cuenta (no son ganancias ni pérdidas)
        val movements = deals
            .filter { it.optString("type") == "DEAL_TYPE_BALANCE" }
            .mapNotNull { d ->
                val t = parseTime(d.optString("time"))
                val amt = d.optDouble("profit", 0.0)
                if (t < fromMillis || amt == 0.0) null
                else Movement(dateMillis = t, amount = amt, note = d.optString("comment", ""), source = "mt5",
                    externalId = "mt5:$login:deal:${d.optString("id")}")
            }

        val trades = byPosition.mapNotNull { (positionId, list) ->
            val closing = list.filter { it.optString("entryType") in setOf("DEAL_ENTRY_OUT", "DEAL_ENTRY_OUT_BY", "DEAL_ENTRY_INOUT") }
            if (closing.isEmpty()) return@mapNotNull null // posición aún abierta
            val closeTime = closing.maxOf { parseTime(it.optString("time")) }
            if (closeTime < fromMillis) return@mapNotNull null
            val net = list.sumOf { it.optDouble("profit", 0.0) + it.optDouble("commission", 0.0) + it.optDouble("swap", 0.0) }
            val entry = list.firstOrNull { it.optString("entryType") == "DEAL_ENTRY_IN" }
            val side = when (entry?.optString("type")) {
                "DEAL_TYPE_BUY" -> "BUY"; "DEAL_TYPE_SELL" -> "SELL"
                else -> if (closing.first().optString("type") == "DEAL_TYPE_SELL") "BUY" else "SELL"
            }
            Trade(
                dateMillis = closeTime,
                symbol = list.first().optString("symbol").ifBlank { "?" },
                pnl = Math.round(net * 100.0) / 100.0,
                comment = "",
                source = "mt5",
                externalId = "mt5:$login:$positionId",
                side = side,
                volume = closing.sumOf { it.optDouble("volume", 0.0) },
            )
        }
        return trades to movements
    }

    private fun parseTime(s: String): Long = runCatching { Instant.parse(s).toEpochMilli() }.getOrDefault(0L)
}
