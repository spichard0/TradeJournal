package com.saul.tradejournal

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

/** Pares que aparecen como botones rápidos al registrar una operación. */
data class TradingPair(val symbol: String, val name: String, val emoji: String)

val COMMON_PAIRS = listOf(
    TradingPair("XAUUSD", "Oro / Dólar", "🥇"),
    TradingPair("EURUSD", "Euro / Dólar", "💶"),
    TradingPair("NAS100", "Nasdaq 100", "📈"),
    TradingPair("BTCUSD", "Bitcoin / Dólar", "₿"),
)

@Entity(tableName = "trades")
data class Trade(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateMillis: Long,
    val symbol: String,
    val pnl: Double,
    val comment: String,
    /** "manual" o "mt5" */
    @ColumnInfo(defaultValue = "manual") val source: String = "manual",
    /** Identificador de la posición en MT5 (para no duplicar al sincronizar). */
    val externalId: String? = null,
    /** BUY / SELL (solo para operaciones importadas). */
    val side: String? = null,
    val volume: Double? = null,
)

/** Depósito (+) o retiro (-) de capital. No cuenta como ganancia ni pérdida. */
@Entity(tableName = "movements")
data class Movement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateMillis: Long,
    val amount: Double,
    val note: String = "",
    @ColumnInfo(defaultValue = "manual") val source: String = "manual",
    val externalId: String? = null,
)

@Dao
abstract class MovementDao {
    @Query("SELECT * FROM movements ORDER BY dateMillis DESC, id DESC")
    abstract fun observeAll(): Flow<List<Movement>>
    @Query("SELECT * FROM movements ORDER BY dateMillis DESC, id DESC")
    abstract suspend fun getAll(): List<Movement>
    @Query("SELECT * FROM movements WHERE externalId = :ext LIMIT 1")
    abstract suspend fun findByExternal(ext: String): Movement?
    @Insert abstract suspend fun insert(m: Movement): Long
    @Update abstract suspend fun update(m: Movement)
    @Delete abstract suspend fun delete(m: Movement)
    @Query("DELETE FROM movements") abstract suspend fun deleteAll()
    @Query("DELETE FROM movements WHERE source = 'mt5'") abstract suspend fun deleteImported()
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertAll(list: List<Movement>)

    @Transaction
    open suspend fun replaceAll(list: List<Movement>) { deleteAll(); insertAll(list) }

    @Transaction
    open suspend fun upsertImported(list: List<Movement>): Int {
        var added = 0
        for (m in list) {
            val ext = m.externalId ?: continue
            val existing = findByExternal(ext)
            if (existing == null) { insert(m); added++ }
            else if (existing.amount != m.amount || existing.dateMillis != m.dateMillis) update(m.copy(id = existing.id, note = existing.note))
        }
        return added
    }
}

@Dao
abstract class TradeDao {
    @Query("SELECT * FROM trades ORDER BY dateMillis DESC, id DESC")
    abstract fun observeAll(): Flow<List<Trade>>

    @Query("SELECT * FROM trades ORDER BY dateMillis DESC, id DESC")
    abstract suspend fun getAll(): List<Trade>

    @Query("SELECT * FROM trades WHERE externalId = :ext LIMIT 1")
    abstract suspend fun findByExternal(ext: String): Trade?

    @Insert abstract suspend fun insert(trade: Trade): Long
    @Update abstract suspend fun update(trade: Trade)
    @Delete abstract suspend fun delete(trade: Trade)

    @Query("DELETE FROM trades") abstract suspend fun deleteAll()
    @Query("DELETE FROM trades WHERE source = 'mt5'") abstract suspend fun deleteImported()
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertAll(trades: List<Trade>)

    @Transaction
    open suspend fun replaceAll(trades: List<Trade>) { deleteAll(); insertAll(trades) }

    /** Inserta o actualiza las operaciones importadas de MT5. Devuelve (nuevas, actualizadas). */
    @Transaction
    open suspend fun upsertImported(trades: List<Trade>): Pair<Int, Int> {
        var added = 0; var updated = 0
        for (t in trades) {
            val ext = t.externalId ?: continue
            val existing = findByExternal(ext)
            if (existing == null) { insert(t); added++ }
            else if (existing.pnl != t.pnl || existing.dateMillis != t.dateMillis) {
                // Conserva el comentario que hayas escrito tú en la app
                update(t.copy(id = existing.id, comment = existing.comment)); updated++
            }
        }
        return added to updated
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE trades ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'")
        db.execSQL("ALTER TABLE trades ADD COLUMN externalId TEXT")
        db.execSQL("ALTER TABLE trades ADD COLUMN side TEXT")
        db.execSQL("ALTER TABLE trades ADD COLUMN volume REAL")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateMillis` INTEGER NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `source` TEXT NOT NULL DEFAULT 'manual', `externalId` TEXT)")
    }
}

@Database(entities = [Trade::class, Movement::class], version = 3, exportSchema = false)
abstract class TradeDatabase : RoomDatabase() {
    abstract fun tradeDao(): TradeDao
    abstract fun movementDao(): MovementDao

    companion object {
        @Volatile private var instance: TradeDatabase? = null
        fun get(context: Context): TradeDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, TradeDatabase::class.java, "trade_journal.db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build().also { instance = it }
            }
    }
}

// ---------- Copias de seguridad (compatibles con la versión 1.x) ----------

fun createBackupJson(trades: List<Trade>, movements: List<Movement>): String =
    JSONObject()
        .put("format", "TradeJournalBackup")
        .put("schemaVersion", 3)
        .put("movements", JSONArray().apply {
            movements.forEach { m ->
                put(JSONObject().put("id", m.id).put("dateMillis", m.dateMillis).put("amount", m.amount)
                    .put("note", m.note).put("source", m.source).put("externalId", m.externalId ?: JSONObject.NULL))
            }
        })
        .put("createdAt", System.currentTimeMillis())
        .put("trades", JSONArray().apply {
            trades.forEach { t ->
                put(JSONObject()
                    .put("id", t.id)
                    .put("dateMillis", t.dateMillis)
                    .put("symbol", t.symbol)
                    .put("pnl", t.pnl)
                    .put("comment", t.comment)
                    .put("source", t.source)
                    .put("externalId", t.externalId ?: JSONObject.NULL)
                    .put("side", t.side ?: JSONObject.NULL)
                    .put("volume", t.volume ?: JSONObject.NULL))
            }
        })
        .toString(2)

class Backup(val trades: List<Trade>, val movements: List<Movement>)

fun parseBackupJson(raw: String): Backup {
    val root = JSONObject(raw)
    require(root.optString("format") == "TradeJournalBackup") { "El archivo no es una copia de TradeJournal." }
    val schema = root.optInt("schemaVersion", -1)
    require(schema in 1..3) { "La versión de esta copia no es compatible." }
    val array = root.optJSONArray("trades") ?: error("La copia no contiene la lista de operaciones.")
    val movArr = root.optJSONArray("movements") ?: JSONArray()
    val movements = buildList {
        for (i in 0 until movArr.length()) {
            val o = movArr.getJSONObject(i)
            add(Movement(
                id = o.optLong("id", 0L).coerceAtLeast(0L),
                dateMillis = o.getLong("dateMillis"),
                amount = o.getDouble("amount"),
                note = o.optString("note", ""),
                source = o.optString("source", "manual"),
                externalId = o.optStringOrNull("externalId"),
            ))
        }
    }
    val trades = buildList {
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            val symbol = o.getString("symbol").trim()
            val pnl = o.getDouble("pnl")
            val date = o.getLong("dateMillis")
            require(symbol.isNotBlank() && pnl.isFinite() && date > 0L) { "La copia contiene una operación inválida." }
            add(Trade(
                id = o.optLong("id", 0L).coerceAtLeast(0L),
                dateMillis = date,
                symbol = symbol,
                pnl = pnl,
                comment = o.optString("comment", ""),
                source = o.optString("source", "manual"),
                externalId = o.optStringOrNull("externalId"),
                side = o.optStringOrNull("side"),
                volume = if (o.isNull("volume") || !o.has("volume")) null else o.optDouble("volume"),
            ))
        }
    }
    return Backup(trades, movements)
}

private fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
