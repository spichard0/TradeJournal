package com.saul.tradejournal

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SyncState(
    val running: Boolean = false,
    val status: String? = null,
    val error: Boolean = false,
)

class TradeViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = TradeDatabase.get(app).tradeDao()
    private val movDao = TradeDatabase.get(app).movementDao()
    private val store = Mt5Store(app)

    val trades = dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val movements = movDao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun saveMovement(m: Movement) = viewModelScope.launch { if (m.id == 0L) movDao.insert(m) else movDao.update(m) }
    fun deleteMovement(m: Movement) = viewModelScope.launch { movDao.delete(m) }

    /** Para corregir un "trade" que en realidad fue un depósito o retiro. */
    fun tradeToMovement(t: Trade) = viewModelScope.launch {
        movDao.insert(Movement(dateMillis = t.dateMillis, amount = t.pnl, note = t.comment))
        dao.delete(t)
    }

    private val _mt5 = MutableStateFlow(store.load())
    val mt5: StateFlow<Mt5Config> = _mt5.asStateFlow()

    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    fun save(t: Trade) = viewModelScope.launch { if (t.id == 0L) dao.insert(t) else dao.update(t) }
    fun delete(t: Trade) = viewModelScope.launch { dao.delete(t) }
    suspend fun backupJson(): String = createBackupJson(dao.getAll(), movDao.getAll())
    suspend fun restore(b: Backup) { dao.replaceAll(b.trades); movDao.replaceAll(b.movements) }

    fun setUndeploy(v: Boolean) { _mt5.value = _mt5.value.copy(undeployAfterSync = v); store.save(_mt5.value) }

    private fun status(s: String) { _sync.value = SyncState(running = true, status = s) }

    /** Conecta la cuenta (la primera vez) y descarga las operaciones cerradas desde [fromMillis]. */
    fun connectAndSync(token: String, login: String, investorPassword: String, server: String, fromMillis: Long) {
        if (_sync.value.running) return
        viewModelScope.launch {
            val api = MetaApiClient(token.trim())
            var accountId = ""
            try {
                status("Conectando…")
                val current = _mt5.value
                accountId = if (current.accountId.isNotBlank() && current.login == login.trim() &&
                    current.server.equals(server.trim(), true) && investorPassword.isBlank()) current.accountId
                else {
                    if (investorPassword.isBlank()) throw Mt5Exception("Escribe la contraseña de inversor.")
                    api.findOrCreateAccount(login.trim(), investorPassword, server.trim(), ::status)
                }
                var cfg = current.copy(token = token.trim(), login = login.trim(), server = server.trim(), accountId = accountId)
                _mt5.value = cfg; store.save(cfg)

                val region = api.deployAndWait(accountId, ::status)
                cfg = cfg.copy(region = region); _mt5.value = cfg; store.save(cfg)

                val (imported, movs) = api.fetchHistory(accountId, region, cfg.login, fromMillis, ::status)
                val (added, updated) = dao.upsertImported(imported)
                val movAdded = movDao.upsertImported(movs)
                cfg = cfg.copy(lastSyncMillis = System.currentTimeMillis()); _mt5.value = cfg; store.save(cfg)

                if (cfg.undeployAfterSync) { status("Apagando el servidor de MetaApi…"); api.undeploy(accountId) }
                _sync.value = SyncState(false,
                    "Listo: ${imported.size} operaciones cerradas · $added nuevas · $updated actualizadas" +
                        if (movs.isNotEmpty()) " · ${movs.size} depósitos/retiros ($movAdded nuevos)." else ".")
            } catch (e: Mt5Exception) {
                _sync.value = SyncState(false, e.message, error = true)
            } catch (e: Exception) {
                _sync.value = SyncState(false, "Error inesperado: ${e.localizedMessage ?: e.javaClass.simpleName}", error = true)
            }
        }
    }

    fun disconnect(removeFromMetaApi: Boolean, deleteImported: Boolean) = viewModelScope.launch {
        val cfg = _mt5.value
        if (removeFromMetaApi && cfg.accountId.isNotBlank() && cfg.token.isNotBlank()) {
            MetaApiClient(cfg.token).run { undeploy(cfg.accountId); removeAccount(cfg.accountId) }
        }
        if (deleteImported) { dao.deleteImported(); movDao.deleteImported() }
        store.clear()
        _mt5.value = Mt5Config()
        _sync.value = SyncState(false, "Cuenta desconectada.")
    }
}
