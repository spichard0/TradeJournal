package com.saul.tradejournal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val Bg = Color(0xFF0B1020)
private val Panel = Color(0xFF151D30)
private val Muted = Color(0xFF91A0B8)
private val Green = Color(0xFF27C995)
private val Red = Color(0xFFFF647C)
private val White = Color(0xFFF4F7FC)
private val Blue = Color(0xFF6C9BFF)

@Entity(tableName = "trades")
data class Trade(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateMillis: Long,
    val symbol: String,
    val pnl: Double,
    val comment: String
)

@Dao
interface TradeDao {
    @Query("SELECT * FROM trades ORDER BY dateMillis DESC, id DESC")
    fun observeAll(): Flow<List<Trade>>
    @Insert suspend fun insert(trade: Trade)
    @Update suspend fun update(trade: Trade)
    @Delete suspend fun delete(trade: Trade)
}

@Database(entities = [Trade::class], version = 1, exportSchema = false)
abstract class TradeDatabase : RoomDatabase() {
    abstract fun tradeDao(): TradeDao
    companion object {
        @Volatile private var instance: TradeDatabase? = null
        fun get(context: android.content.Context): TradeDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext, TradeDatabase::class.java, "trade_journal.db"
                ).build().also { instance = it }
            }
    }
}

class TradeViewModel(private val dao: TradeDao) : ViewModel() {
    val trades = dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun save(t: Trade) = viewModelScope.launch { if (t.id == 0L) dao.insert(t) else dao.update(t) }
    fun delete(t: Trade) = viewModelScope.launch { dao.delete(t) }
}
class TradeVmFactory(private val dao: TradeDao) : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = TradeViewModel(dao) as T
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dao = TradeDatabase.get(this).tradeDao()
        setContent { val vm: TradeViewModel = viewModel(factory = TradeVmFactory(dao)); TradeJournalApp(vm) }
    }
}

private fun money(v: Double) = (if (v < 0) "-$" else "$") + String.format(Locale.US, "%,.2f", abs(v))
private fun dateText(ms: Long) = SimpleDateFormat("dd MMM yyyy", Locale("es", "ES")).format(Date(ms))
private fun dayKey(ms: Long) = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ms))
private fun monthTitle(c: Calendar) = SimpleDateFormat("MMMM yyyy", Locale("es", "ES")).format(c.time)
    .replaceFirstChar { it.uppercase() }

@Composable
fun TradeJournalApp(vm: TradeViewModel) {
    val trades by vm.trades.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Trade?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<Long?>(null) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, background = Bg, surface = Panel, onSurface = White)) {
        Scaffold(
            containerColor = Bg,
            floatingActionButton = {
                FloatingActionButton(onClick = { editing = null; showEditor = true }, containerColor = Blue) {
                    Icon(Icons.Default.Add, contentDescription = "Nueva operación")
                }
            },
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Default.Dashboard, null) }, label = { Text("Resumen") })
                    NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Default.CalendarMonth, null) }, label = { Text("Calendario") })
                    NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.Default.ReceiptLong, null) }, label = { Text("Operaciones") })
                }
            }
        ) { padding ->
            when (tab) {
                0 -> Dashboard(trades, Modifier.padding(padding))
                1 -> CalendarScreen(trades, selectedDay, { selectedDay = it }, { editing = it; showEditor = true }, Modifier.padding(padding))
                else -> TradesScreen(trades, { editing = it; showEditor = true }, { vm.delete(it) }, Modifier.padding(padding))
            }
        }
        if (showEditor) TradeEditor(editing, { showEditor = false }, { vm.save(it); showEditor = false })
    }
}

@Composable
private fun Title(text: String, sub: String? = null) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(text, color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = Muted, fontSize = 13.sp)
    }
}
@Composable
private fun Stat(label: String, value: String, color: Color = White, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(15.dp)) {
            Text(label, color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}
@Composable
private fun Dashboard(trades: List<Trade>, modifier: Modifier = Modifier) {
    val wins = trades.filter { it.pnl > 0 }
    val losses = trades.filter { it.pnl < 0 }
    val net = trades.sumOf { it.pnl }
    val winRate = if (trades.isEmpty()) 0.0 else wins.size * 100.0 / trades.size
    LazyColumn(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Title("TradeJournal", "Tu rendimiento de trading, de un vistazo")
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("BENEFICIO NETO", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(money(net), color = if (net >= 0) Green else Red, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text("${trades.size} operaciones registradas", color = Muted, fontSize = 12.sp)
                }
            }
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Ganancias", money(wins.sumOf { it.pnl }), Green, Modifier.weight(1f))
            Stat("Pérdidas", money(losses.sumOf { it.pnl }), Red, Modifier.weight(1f))
        } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Win rate", String.format(Locale.US, "%.1f%%", winRate), Blue, Modifier.weight(1f))
            Stat("Operaciones", trades.size.toString(), White, Modifier.weight(1f))
        } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Ganadoras", wins.size.toString(), Green, Modifier.weight(1f))
            Stat("Perdedoras", losses.size.toString(), Red, Modifier.weight(1f))
        } }
        if (trades.isEmpty()) item { Text("Aún no tienes operaciones. Pulsa + para registrar tu primera entrada.", color = Muted) }
    }
}

@Composable
private fun CalendarScreen(trades: List<Trade>, selectedDay: Long?, onSelect: (Long) -> Unit,
                           onEdit: (Trade) -> Unit, modifier: Modifier = Modifier) {
    var offset by remember { mutableIntStateOf(0) }
    val cal = remember(offset) { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, offset) } }
    val first = cal.get(Calendar.DAY_OF_WEEK) - 1
    val count = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val grouped = trades.groupBy { dayKey(it.dateMillis) }
    val selectedKey = selectedDay?.let { dayKey(it) }
    Column(modifier.fillMaxSize().padding(16.dp)) {
        Title("Calendario", "Verde: día positivo · Rojo: día negativo")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { offset-- }) { Text("‹ Anterior") }
            Text(monthTitle(cal), color = White, fontWeight = FontWeight.Bold)
            TextButton(onClick = { offset++ }) { Text("Siguiente ›") }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("D", "L", "M", "X", "J", "V", "S").forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(it, color = Muted) } }
        }
        Spacer(Modifier.height(6.dp))
        val cells = ((first + count + 6) / 7) * 7
        for (week in 0 until cells / 7) Row(Modifier.fillMaxWidth()) {
            for (col in 0..6) {
                val day = week * 7 + col - first + 1
                Box(Modifier.weight(1f).padding(2.dp).aspectRatio(0.9f)) {
                    if (day in 1..count) {
                        val d = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, day) }
                        val list = grouped[dayKey(d.timeInMillis)].orEmpty()
                        val total = list.sumOf { it.pnl }
                        val bg = when { list.isEmpty() -> Panel; total >= 0 -> Green.copy(alpha = .22f); else -> Red.copy(alpha = .22f) }
                        Column(Modifier.fillMaxSize().background(bg, RoundedCornerShape(9.dp))
                            .clickable { onSelect(d.timeInMillis) }.padding(3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(day.toString(), color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            if (list.isNotEmpty()) Text(if (total >= 0) "+" else "-", color = if (total >= 0) Green else Red, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(if (selectedDay == null) "Selecciona un día" else "Operaciones del ${dateText(selectedDay)}", color = White, fontWeight = FontWeight.Bold)
        val dayTrades = if (selectedKey == null) emptyList() else grouped[selectedKey].orEmpty()
        if (dayTrades.isEmpty()) Text("No hay operaciones para este día.", color = Muted, modifier = Modifier.padding(top = 8.dp))
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(dayTrades) { TradeRow(it, { onEdit(it) }, null) } }
    }
}

@Composable
private fun TradesScreen(trades: List<Trade>, onEdit: (Trade) -> Unit, onDelete: (Trade) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(18.dp)) {
        Title("Operaciones", "${trades.size} registros guardados")
        if (trades.isEmpty()) Text("Todavía no has registrado operaciones.", color = Muted)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(trades, key = { it.id }) { t -> TradeRow(t, { onEdit(t) }, { onDelete(t) }) }
        }
    }
}
@Composable
private fun TradeRow(t: Trade, onEdit: () -> Unit, onDelete: (() -> Unit)?) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.symbol, color = White, fontWeight = FontWeight.Bold)
                    Text(dateText(t.dateMillis), color = Muted, fontSize = 12.sp)
                }
                Text(money(t.pnl), color = if (t.pnl >= 0) Green else Red, fontWeight = FontWeight.Bold)
                IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Editar", tint = Muted) }
                if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Eliminar", tint = Red) }
            }
            if (t.comment.isNotBlank()) Text(t.comment, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TradeEditor(initial: Trade?, onDismiss: () -> Unit, onSave: (Trade) -> Unit) {
    var symbol by remember { mutableStateOf(initial?.symbol ?: "") }
    var amount by remember { mutableStateOf(initial?.pnl?.toString() ?: "") }
    var comment by remember { mutableStateOf(initial?.comment ?: "") }
    var date by remember { mutableLongStateOf(initial?.dateMillis ?: System.currentTimeMillis()) }
    var error by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    val picker = rememberDatePickerState(initialSelectedDateMillis = date)
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel,
        title = { Text(if (initial == null) "Nueva operación" else "Editar operación", color = White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(symbol, { symbol = it }, label = { Text("Activo / par (ej. XAUUSD)") }, singleLine = true)
                OutlinedTextField(amount, { amount = it.replace(',', '.') }, label = { Text("Resultado (+ganancia / -pérdida)") }, singleLine = true)
                OutlinedButton(onClick = { showDate = true }, modifier = Modifier.fillMaxWidth()) { Text("Fecha: ${dateText(date)}") }
                OutlinedTextField(comment, { comment = it }, label = { Text("Comentario / análisis") }, minLines = 3)
                if (error) Text("Introduce un activo y un importe válido.", color = Red, fontSize = 12.sp)
                Text("Usa importes positivos para ganancias y negativos para pérdidas.", color = Muted, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = amount.toDoubleOrNull()
                if (symbol.isBlank() || value == null) error = true
                else onSave(Trade(initial?.id ?: 0, date, symbol.trim(), value, comment.trim()))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
    if (showDate) DatePickerDialog(
        onDismissRequest = { showDate = false },
        confirmButton = { TextButton(onClick = { date = picker.selectedDateMillis ?: date; showDate = false }) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancelar") } }
    ) { DatePicker(state = picker) }
}
