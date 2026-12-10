@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.saul.tradejournal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val Bg = Color(0xFFF4F6FA)
private val Panel = Color(0xFFFFFFFF)
private val Muted = Color(0xFF667085)
private val Ink = Color(0xFF172033)
private val Green = Color(0xFF12945F)
private val Red = Color(0xFFD9364F)
private val Blue = Color(0xFF2563EB)
private val Line = Color(0xFFE4E8F0)

private val ES = Locale("es", "ES")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: TradeViewModel = viewModel()
            MaterialTheme(colorScheme = lightColorScheme(primary = Blue, background = Bg, surface = Panel, onSurface = Ink)) {
                TradeJournalApp(vm)
            }
        }
    }
}

// ---------- Formato ----------

private fun money(v: Double) = (if (v < 0) "-$" else "$") + String.format(Locale.US, "%,.2f", abs(v))
private fun signedMoney(v: Double) = (if (v > 0) "+" else "") + money(v)

/** Monto corto para que quepa en la celda del calendario: +125.50, -40, +1.25K */
private fun compact(v: Double): String {
    val sign = if (v > 0) "+" else if (v < 0) "-" else ""
    val a = abs(v)
    val body = when {
        a >= 100_000 -> String.format(Locale.US, "%.0fK", a / 1000)
        a >= 1_000 -> String.format(Locale.US, "%.2fK", a / 1000).replace(".00K", "K")
        a == Math.floor(a) -> String.format(Locale.US, "%.0f", a)
        else -> String.format(Locale.US, "%.2f", a)
    }
    return sign + body
}

private fun dateText(ms: Long) = SimpleDateFormat("dd MMM yyyy", ES).format(Date(ms))
private fun dayHeader(ms: Long) = SimpleDateFormat("EEEE d 'de' MMMM", ES).format(Date(ms)).replaceFirstChar { it.uppercase() }
private fun timeText(ms: Long) = SimpleDateFormat("HH:mm", ES).format(Date(ms))
private fun dayKey(ms: Long) = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ms))
private fun monthTitle(c: Calendar) = SimpleDateFormat("MMMM yyyy", ES).format(c.time).replaceFirstChar { it.uppercase() }
private fun pnlColor(v: Double) = if (v > 0) Green else if (v < 0) Red else Muted
private fun pairName(symbol: String) = COMMON_PAIRS.firstOrNull { it.symbol == symbol }?.name

/** El DatePicker trabaja en UTC; se convierte para no cambiar de día. */
private fun utcPickerToLocal(utcMillis: Long, keepTimeOf: Long): Long {
    val utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    val keep = Calendar.getInstance().apply { timeInMillis = keepTimeOf }
    return Calendar.getInstance().apply {
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH),
            keep.get(Calendar.HOUR_OF_DAY), keep.get(Calendar.MINUTE), 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
private fun localToUtcPicker(localMillis: Long): Long {
    val l = Calendar.getInstance().apply { timeInMillis = localMillis }
    return Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
        clear(); set(l.get(Calendar.YEAR), l.get(Calendar.MONTH), l.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

// ---------- App ----------

@Composable
fun TradeJournalApp(vm: TradeViewModel) {
    val trades by vm.trades.collectAsState()
    val movements by vm.movements.collectAsState()
    var editingMovement by remember { mutableStateOf<Movement?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Trade?>(null) }
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                val items = listOf(
                    Triple("Registrar", Icons.Default.AddCircle, 0),
                    Triple("Historial", Icons.AutoMirrored.Filled.ReceiptLong, 1),
                    Triple("Calendario", Icons.Default.CalendarMonth, 2),
                    Triple("MT5", Icons.Default.Sync, 3),
                    Triple("Respaldo", Icons.Default.Backup, 4),
                )
                items.forEach { (label, icon, i) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Icon(icon, null) }, label = { Text(label, fontSize = 11.sp, maxLines = 1) })
                }
            }
        }
    ) { padding ->
        val mod = Modifier.padding(padding)
        when (tab) {
            0 -> RegisterScreen(trades, movements, onSave = { vm.save(it) }, onSaveMovement = { vm.saveMovement(it) }, snackbar, mod)
            1 -> HistoryScreen(trades, movements, onEdit = { editing = it }, onDelete = { vm.delete(it) },
                onEditMovement = { editingMovement = it }, onDeleteMovement = { vm.deleteMovement(it) }, mod)
            2 -> CalendarScreen(trades, movements, onEdit = { editing = it }, mod)
            3 -> Mt5Screen(vm, mod)
            else -> BackupScreen(vm, trades.size, mod)
        }
    }
    editing?.let { t -> TradeEditor(t, onDismiss = { editing = null }, onSave = { vm.save(it); editing = null },
        onConvert = { vm.tradeToMovement(t); editing = null }) }
    editingMovement?.let { m -> MovementEditor(m, onDismiss = { editingMovement = null }, onSave = { vm.saveMovement(it); editingMovement = null }) }
}

// ---------- Componentes ----------

@Composable
private fun Title(text: String, sub: String? = null) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(text, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun PanelCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color = Ink, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(label, color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text(value, color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SourceBadge(t: Trade) {
    if (t.source == "mt5") {
        Text("MT5", color = Blue, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.background(Blue.copy(alpha = .1f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

@Composable
private fun TradeRow(t: Trade, onEdit: () -> Unit, onDelete: (() -> Unit)?) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(15.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(t.symbol, color = Ink, fontWeight = FontWeight.Bold)
                        SourceBadge(t)
                        if (t.side != null) Text(if (t.side == "BUY") "Compra" else "Venta", color = Muted, fontSize = 11.sp)
                    }
                    Text(listOfNotNull(pairName(t.symbol), dateText(t.dateMillis) + " · " + timeText(t.dateMillis),
                        t.volume?.let { String.format(Locale.US, "%.2f lotes", it) }).joinToString(" · "),
                        color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(signedMoney(t.pnl), color = pnlColor(t.pnl), fontWeight = FontWeight.Bold)
                if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Eliminar", tint = Muted) }
            }
            if (t.comment.isNotBlank()) Text(t.comment, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun PairPicker(symbol: String, onChange: (String) -> Unit) {
    val isCustom = COMMON_PAIRS.none { it.symbol == symbol }
    var custom by remember { mutableStateOf(isCustom) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        COMMON_PAIRS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { p ->
                    val sel = !custom && symbol == p.symbol
                    Row(
                        Modifier.weight(1f)
                            .background(if (sel) Blue.copy(alpha = .1f) else Panel, RoundedCornerShape(14.dp))
                            .border(BorderStroke(if (sel) 2.dp else 1.dp, if (sel) Blue else Line), RoundedCornerShape(14.dp))
                            .clickable { custom = false; onChange(p.symbol) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(p.emoji, fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(p.symbol, color = if (sel) Blue else Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(p.name, color = Muted, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (custom) {
            OutlinedTextField(value = if (isCustom) symbol else "", onValueChange = { onChange(it.uppercase(Locale.ROOT).trim()) },
                label = { Text("Símbolo (ej. GBPUSD, US30)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        } else {
            TextButton(onClick = { custom = true; onChange("") }) { Text("Otro par…") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(date: Long, onChange: (Long) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { show = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Icon(Icons.Default.Event, null); Spacer(Modifier.width(8.dp))
        val today = dayKey(date) == dayKey(System.currentTimeMillis())
        Text(if (today) "Hoy, ${dateText(date)}" else dateText(date))
    }
    if (show) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = localToUtcPicker(date))
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = { TextButton(onClick = { picker.selectedDateMillis?.let { onChange(utcPickerToLocal(it, date)) }; show = false }) { Text("Aceptar") } },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Cancelar") } }
        ) { DatePicker(state = picker) }
    }
}

private fun parseAmount(s: String) = s.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
private fun cleanAmount(s: String): String {
    val f = s.filter { it.isDigit() || it == '.' || it == ',' }.replace(',', '.')
    val i = f.indexOf('.')
    return if (i < 0) f else f.substring(0, i + 1) + f.substring(i + 1).replace(".", "")
}

private val Orange = Color(0xFFE07B00)

/** Resumen de capital: lo depositado no cuenta como beneficio. */
@Composable
private fun CapitalCard(trades: List<Trade>, movements: List<Movement>) {
    val deposits = movements.filter { it.amount > 0 }.sumOf { it.amount }
    val withdrawals = movements.filter { it.amount < 0 }.sumOf { -it.amount }
    val profit = trades.sumOf { it.pnl }
    val netDeposited = deposits - withdrawals
    val balance = netDeposited + profit
    val roi = if (deposits > 0) profit / deposits * 100 else null
    PanelCard {
        Text("BENEFICIO REAL (solo trades)", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(signedMoney(profit), color = pnlColor(profit), fontSize = 32.sp, fontWeight = FontWeight.Bold)
            if (roi != null) {
                Spacer(Modifier.width(8.dp))
                Text(String.format(Locale.US, "%+.1f%%", roi), color = pnlColor(profit), fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 5.dp))
            }
        }
        HorizontalDivider(color = Line)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Depositado", color = Muted, fontSize = 11.sp)
                Text(money(deposits), color = Blue, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("Retirado", color = Muted, fontSize = 11.sp)
                Text(money(withdrawals), color = Orange, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("Balance", color = Muted, fontSize = 11.sp)
                Text(money(balance), color = Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        Text("Balance = depositado − retirado + beneficio real. La rentabilidad se calcula sobre lo depositado.",
            color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun MovementRow(m: Movement, onEdit: () -> Unit, onDelete: (() -> Unit)?) {
    val isDep = m.amount >= 0
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(15.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (isDep) Icons.Default.AccountBalanceWallet else Icons.Default.Payments, null, tint = if (isDep) Blue else Orange)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (isDep) "Depósito" else "Retiro", color = Ink, fontWeight = FontWeight.Bold)
                    if (m.source == "mt5") Text("MT5", color = Blue, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Blue.copy(alpha = .1f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                }
                Text(listOf(dateText(m.dateMillis), m.note).filter { it.isNotBlank() }.joinToString(" · "),
                    color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text((if (isDep) "+" else "") + money(m.amount), color = if (isDep) Blue else Orange, fontWeight = FontWeight.Bold)
            if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Eliminar", tint = Muted) }
        }
    }
}

// ---------- 1. Registrar ----------

@Composable
private fun RegisterScreen(
    trades: List<Trade>, movements: List<Movement>,
    onSave: (Trade) -> Unit, onSaveMovement: (Movement) -> Unit,
    snackbar: SnackbarHostState, modifier: Modifier,
) {
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = trade, 1 = depósito/retiro
    var symbol by rememberSaveable { mutableStateOf("XAUUSD") }
    var amount by rememberSaveable { mutableStateOf("") }
    var comment by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val todayKey = dayKey(System.currentTimeMillis())
    val today = trades.filter { dayKey(it.dateMillis) == todayKey }
    val todayTotal = today.sumOf { it.pnl }

    fun submit(negative: Boolean) {
        val v = parseAmount(amount)
        error = when {
            mode == 0 && symbol.isBlank() -> "Elige o escribe un par."
            v == null -> "Escribe un monto válido."
            else -> null
        }
        if (error != null || v == null) return
        val ms = if (dayKey(date) == todayKey) System.currentTimeMillis() else date
        val msg = if (mode == 0) {
            onSave(Trade(dateMillis = ms, symbol = symbol, pnl = if (negative) -v else v, comment = comment.trim()))
            "$symbol ${if (negative) "pérdida" else "ganancia"} de ${money(v)} guardada"
        } else {
            onSaveMovement(Movement(dateMillis = ms, amount = if (negative) -v else v, note = comment.trim()))
            "${if (negative) "Retiro" else "Depósito"} de ${money(v)} guardado"
        }
        focus.clearFocus()
        amount = ""; comment = ""
        scope.launch { snackbar.showSnackbar(msg) }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Title("Registrar", "Trades, depósitos y retiros") }
            Column(horizontalAlignment = Alignment.End) {
                Text("HOY", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(signedMoney(todayTotal), color = pnlColor(todayTotal), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${today.size} operaciones", color = Muted, fontSize = 11.sp)
            }
        }

        CapitalCard(trades, movements)

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(selected = mode == 0, onClick = { mode = 0; error = null }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                Text("Trade")
            }
            SegmentedButton(selected = mode == 1, onClick = { mode = 1; error = null }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                Text("Depósito / Retiro")
            }
        }

        if (mode == 0) PanelCard {
            Text("Par", color = Ink, fontWeight = FontWeight.SemiBold)
            PairPicker(symbol) { symbol = it }
        } else PanelCard {
            Text("El dinero que metes o sacas de la cuenta se guarda aparte: no suma ni resta a tu beneficio.",
                color = Muted, fontSize = 13.sp)
        }

        PanelCard {
            Text("Monto (USD)", color = Ink, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = amount, onValueChange = { amount = cleanAmount(it) },
                placeholder = { Text("0.00") }, singleLine = true,
                leadingIcon = { Text("$", fontSize = 22.sp, color = Muted) },
                textStyle = LocalTextStyle.current.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            DateField(date) { date = it }
            OutlinedTextField(comment, { comment = it }, label = { Text("Nota (opcional)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
            if (error != null) Text(error!!, color = Red, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val (posLabel, posColor, posIcon) = if (mode == 0) Triple("Ganancia", Green, Icons.Default.TrendingUp)
                    else Triple("Depositar", Blue, Icons.Default.AccountBalanceWallet)
                val (negLabel, negColor, negIcon) = if (mode == 0) Triple("Pérdida", Red, Icons.Default.TrendingDown)
                    else Triple("Retirar", Orange, Icons.Default.Payments)
                Button(onClick = { submit(false) }, modifier = Modifier.weight(1f).height(58.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = posColor), shape = RoundedCornerShape(14.dp)) {
                    Icon(posIcon, null); Spacer(Modifier.width(6.dp))
                    Text(posLabel, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Button(onClick = { submit(true) }, modifier = Modifier.weight(1f).height(58.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = negColor), shape = RoundedCornerShape(14.dp)) {
                    Icon(negIcon, null); Spacer(Modifier.width(6.dp))
                    Text(negLabel, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (mode == 0 && trades.isNotEmpty()) {
            Text("Últimas operaciones", color = Ink, fontWeight = FontWeight.Bold)
            trades.take(5).forEach { TradeRow(it, onEdit = {}, onDelete = null) }
        }
        if (mode == 1 && movements.isNotEmpty()) {
            Text("Últimos movimientos", color = Ink, fontWeight = FontWeight.Bold)
            movements.take(5).forEach { MovementRow(it, onEdit = {}, onDelete = null) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------- 2. Historial ----------

@Composable
private fun HistoryScreen(
    trades: List<Trade>, movements: List<Movement>,
    onEdit: (Trade) -> Unit, onDelete: (Trade) -> Unit,
    onEditMovement: (Movement) -> Unit, onDeleteMovement: (Movement) -> Unit,
    modifier: Modifier,
) {
    var view by rememberSaveable { mutableIntStateOf(0) } // 0 trades, 1 depósitos/retiros
    var filter by rememberSaveable { mutableStateOf("Todos") }
    var source by rememberSaveable { mutableStateOf("Todas") }
    var toDelete by remember { mutableStateOf<Trade?>(null) }
    var movToDelete by remember { mutableStateOf<Movement?>(null) }
    val symbols = listOf("Todos") + trades.map { it.symbol }.distinct().sorted()
    val shown = trades.filter { (filter == "Todos" || it.symbol == filter) &&
        (source == "Todas" || (source == "Manual" && it.source == "manual") || (source == "MT5" && it.source == "mt5")) }
    val wins = shown.filter { it.pnl > 0 }
    val losses = shown.filter { it.pnl < 0 }
    val winRate = if (shown.isEmpty()) 0.0 else wins.size * 100.0 / shown.size
    val byDay = shown.groupBy { dayKey(it.dateMillis) }.toList().sortedByDescending { it.first }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Title("Historial", "${trades.size} operaciones · ${movements.size} depósitos/retiros") }
        item { CapitalCard(trades, movements) }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(selected = view == 0, onClick = { view = 0 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Trades") }
                SegmentedButton(selected = view == 1, onClick = { view = 1 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Depósitos / Retiros") }
            }
        }
        if (view == 0) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Ganancias", money(wins.sumOf { it.pnl }), Green, Modifier.weight(1f))
                    Stat("Pérdidas", money(losses.sumOf { it.pnl }), Red, Modifier.weight(1f))
                    Stat("Win rate", String.format(Locale.US, "%.0f%%", winRate), Blue, Modifier.weight(1f))
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(symbols) { s -> FilterChip(selected = filter == s, onClick = { filter = s }, label = { Text(s) }) }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Todas", "Manual", "MT5").forEach { s -> FilterChip(selected = source == s, onClick = { source = s }, label = { Text(s) }) }
                }
            }
            if (filter != "Todos" || source != "Todas") item {
                val net = shown.sumOf { it.pnl }
                Text("Resultado con este filtro: ${signedMoney(net)}", color = pnlColor(net), fontWeight = FontWeight.Bold)
            }
            if (shown.isEmpty()) item { Text("No hay operaciones todavía. Regístralas en la pestaña Registrar o sincroniza MT5.", color = Muted) }
            byDay.forEach { (_, list) ->
                val total = list.sumOf { it.pnl }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dayHeader(list.first().dateMillis), color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(signedMoney(total), color = pnlColor(total), fontWeight = FontWeight.Bold)
                    }
                }
                items(list, key = { "t" + it.id }) { t -> TradeRow(t, { onEdit(t) }, { toDelete = t }) }
            }
        } else {
            if (movements.isEmpty()) item {
                Text("No hay depósitos ni retiros. Agrégalos en Registrar → Depósito / Retiro, o se cargan solos al sincronizar MT5.", color = Muted)
            }
            items(movements, key = { "m" + it.id }) { m -> MovementRow(m, { onEditMovement(m) }, { movToDelete = m }) }
        }
    }
    toDelete?.let { t ->
        AlertDialog(onDismissRequest = { toDelete = null }, containerColor = Panel,
            title = { Text("¿Eliminar operación?") },
            text = { Text("${t.symbol} · ${signedMoney(t.pnl)} · ${dateText(t.dateMillis)}") },
            confirmButton = { TextButton(onClick = { onDelete(t); toDelete = null }) { Text("Eliminar", color = Red) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } })
    }
    movToDelete?.let { m ->
        AlertDialog(onDismissRequest = { movToDelete = null }, containerColor = Panel,
            title = { Text(if (m.amount >= 0) "¿Eliminar depósito?" else "¿Eliminar retiro?") },
            text = { Text("${money(abs(m.amount))} · ${dateText(m.dateMillis)}") },
            confirmButton = { TextButton(onClick = { onDeleteMovement(m); movToDelete = null }) { Text("Eliminar", color = Red) } },
            dismissButton = { TextButton(onClick = { movToDelete = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun MovementEditor(initial: Movement, onDismiss: () -> Unit, onSave: (Movement) -> Unit) {
    var amount by remember { mutableStateOf(String.format(Locale.US, "%.2f", abs(initial.amount))) }
    var isWithdrawal by remember { mutableStateOf(initial.amount < 0) }
    var note by remember { mutableStateOf(initial.note) }
    var date by remember { mutableLongStateOf(initial.dateMillis) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel,
        title = { Text("Editar movimiento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !isWithdrawal, onClick = { isWithdrawal = false }, label = { Text("Depósito") }, modifier = Modifier.weight(1f))
                    FilterChip(selected = isWithdrawal, onClick = { isWithdrawal = true }, label = { Text("Retiro") }, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(amount, { amount = cleanAmount(it) }, label = { Text("Monto (USD)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                DateField(date) { date = it }
                OutlinedTextField(note, { note = it }, label = { Text("Nota") }, modifier = Modifier.fillMaxWidth())
                if (error) Text("Escribe un monto válido.", color = Red, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = parseAmount(amount)
                if (v == null) error = true
                else onSave(initial.copy(amount = if (isWithdrawal) -v else v, note = note.trim(), dateMillis = date))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

// ---------- 3. Calendario ----------

@Composable
private fun CalendarScreen(trades: List<Trade>, movements: List<Movement>, onEdit: (Trade) -> Unit, modifier: Modifier) {
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val cal = remember(offset) { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, offset) } }
    val firstCol = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // lunes = 0
    val count = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val grouped = remember(trades) { trades.groupBy { dayKey(it.dateMillis) } }
    val monthPrefix = SimpleDateFormat("yyyyMM", Locale.US).format(cal.time)
    val monthTrades = trades.filter { dayKey(it.dateMillis).startsWith(monthPrefix) }
    val monthTotal = monthTrades.sumOf { it.pnl }
    val dayTotals = monthTrades.groupBy { dayKey(it.dateMillis) }.mapValues { e -> e.value.sumOf { it.pnl } }
    val todayKey = dayKey(System.currentTimeMillis())

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Title("Calendario", "Total ganado o perdido por día") }
        item {
            PanelCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { offset--; selected = null }) { Icon(Icons.Default.ChevronLeft, "Mes anterior") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(monthTitle(cal), color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(signedMoney(monthTotal), color = pnlColor(monthTotal), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text("${dayTotals.count { it.value > 0 }} días verdes · ${dayTotals.count { it.value < 0 }} días rojos",
                            color = Muted, fontSize = 12.sp)
                        val monthMov = movements.filter { dayKey(it.dateMillis).startsWith(monthPrefix) }
                        if (monthMov.isNotEmpty()) {
                            val dep = monthMov.filter { it.amount > 0 }.sumOf { it.amount }
                            val ret = monthMov.filter { it.amount < 0 }.sumOf { -it.amount }
                            Text(listOfNotNull(
                                if (dep > 0) "Depositado ${money(dep)}" else null,
                                if (ret > 0) "Retirado ${money(ret)}" else null
                            ).joinToString(" · ") + " (no cuenta)", color = Blue, fontSize = 11.sp)
                        }
                    }
                    IconButton(onClick = { offset++; selected = null }) { Icon(Icons.Default.ChevronRight, "Mes siguiente") }
                }
            }
        }
        item {
            Column(Modifier.background(Panel, RoundedCornerShape(18.dp)).padding(6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    listOf("L", "M", "X", "J", "V", "S", "D").forEach {
                        Box(Modifier.weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(it, color = Muted, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
                val cells = ((firstCol + count + 6) / 7) * 7
                for (week in 0 until cells / 7) Row(Modifier.fillMaxWidth()) {
                    for (col in 0..6) {
                        val day = week * 7 + col - firstCol + 1
                        Box(Modifier.weight(1f).padding(2.dp).aspectRatio(0.74f)) {
                            if (day in 1..count) {
                                val key = monthPrefix + String.format(Locale.US, "%02d", day)
                                val list = grouped[key].orEmpty()
                                val total = list.sumOf { it.pnl }
                                val bg = when {
                                    list.isEmpty() -> Bg
                                    total > 0 -> Green.copy(alpha = .16f)
                                    total < 0 -> Red.copy(alpha = .16f)
                                    else -> Blue.copy(alpha = .08f)
                                }
                                val border = when {
                                    key == selected -> BorderStroke(2.dp, Blue)
                                    key == todayKey -> BorderStroke(1.dp, Ink.copy(alpha = .4f))
                                    else -> null
                                }
                                Column(
                                    Modifier.fillMaxSize()
                                        .background(bg, RoundedCornerShape(10.dp))
                                        .then(if (border != null) Modifier.border(border, RoundedCornerShape(10.dp)) else Modifier)
                                        .clickable { selected = if (selected == key) null else key }
                                        .padding(horizontal = 1.dp, vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(day.toString(), color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Spacer(Modifier.weight(1f))
                                    if (list.isNotEmpty()) {
                                        Text(compact(total), color = pnlColor(total), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1, textAlign = TextAlign.Center, letterSpacing = (-0.3).sp)
                                        Text("${list.size} op", color = Muted, fontSize = 8.sp, maxLines = 1)
                                    }
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        val sel = selected
        if (sel != null) {
            val list = grouped[sel].orEmpty()
            item {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val ms = SimpleDateFormat("yyyyMMdd", Locale.US).parse(sel)?.time ?: 0L
                    Text(dayHeader(ms), color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (list.isNotEmpty()) Text(signedMoney(list.sumOf { it.pnl }), color = pnlColor(list.sumOf { it.pnl }), fontWeight = FontWeight.Bold)
                }
            }
            if (list.isEmpty()) item { Text("Sin operaciones este día.", color = Muted) }
            items(list, key = { it.id }) { t -> TradeRow(t, { onEdit(t) }, null) }
        } else item {
            Text("Toca un día para ver sus operaciones.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(4.dp))
        }
    }
}

// ---------- 4. MetaTrader 5 ----------

@Composable
private fun Mt5Screen(vm: TradeViewModel, modifier: Modifier) {
    val cfg by vm.mt5.collectAsState()
    val sync by vm.sync.collectAsState()
    val connected = cfg.accountId.isNotBlank()
    var token by rememberSaveable(cfg.token) { mutableStateOf(cfg.token) }
    var login by rememberSaveable(cfg.login) { mutableStateOf(cfg.login) }
    var server by rememberSaveable(cfg.server) { mutableStateOf(cfg.server) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var days by rememberSaveable { mutableIntStateOf(30) }
    var from by rememberSaveable { mutableLongStateOf(0L) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(!connected) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current

    fun fromMillis(): Long = when {
        from > 0 -> from
        connected && cfg.lastSyncMillis > 0 && days == 0 -> cfg.lastSyncMillis - 2 * 86_400_000L
        else -> System.currentTimeMillis() - days.coerceAtLeast(1) * 86_400_000L
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Title("MetaTrader 5", "Carga tus trades con la cuenta de inversor")

        if (connected) PanelCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Green, CircleShape)); Spacer(Modifier.width(8.dp))
                Text("Cuenta ${cfg.login}", color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { confirmDisconnect = true }) { Text("Desconectar", color = Red) }
            }
            Text(cfg.server, color = Muted, fontSize = 13.sp)
            Text(if (cfg.lastSyncMillis > 0) "Última sincronización: ${dateText(cfg.lastSyncMillis)} ${timeText(cfg.lastSyncMillis)}" else "Aún no se ha sincronizado",
                color = Muted, fontSize = 12.sp)
        }

        PanelCard {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showHelp = !showHelp }) {
                Icon(Icons.Default.Info, null, tint = Blue); Spacer(Modifier.width(8.dp))
                Text("¿Cómo funciona?", color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(if (showHelp) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = Muted)
            }
            if (showHelp) {
                Text("MetaTrader 5 no permite que otras apps se conecten directo, así que la app usa MetaApi, un servicio que abre tu cuenta en la nube y devuelve el historial.\n\n" +
                    "1. Crea una cuenta gratis en metaapi.cloud.\n" +
                    "2. Copia tu token de API (menú API access → Generate token).\n" +
                    "3. Pega aquí el token, tu número de cuenta MT5, la contraseña de INVERSOR y el servidor tal cual aparece en MT5.\n\n" +
                    "La contraseña de inversor es de solo lectura: nadie puede abrir ni cerrar operaciones con ella. La app no la guarda; solo se envía a MetaApi al conectar.",
                    color = Muted, fontSize = 13.sp)
                OutlinedButton(onClick = { uri.openUri("https://app.metaapi.cloud/api-access/generate-token") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.OpenInNew, null); Spacer(Modifier.width(6.dp)); Text("Obtener token en MetaApi")
                }
            }
        }

        PanelCard {
            Text(if (connected) "Datos de conexión" else "Conectar cuenta", color = Ink, fontWeight = FontWeight.Bold)
            OutlinedTextField(token, { token = it.trim() }, label = { Text("Token de MetaApi") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(login, { login = it.filter(Char::isDigit) }, label = { Text("Número de cuenta (login)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(if (connected) "Contraseña de inversor (solo si cambió)" else "Contraseña de inversor") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (showPass) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton(onClick = { showPass = !showPass }) { Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } })
            OutlinedTextField(server, { server = it.trim() }, label = { Text("Servidor (ej. Exness-MT5Real8)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }

        PanelCard {
            Text("¿Desde cuándo cargar?", color = Ink, fontWeight = FontWeight.Bold)
            val options = buildList {
                if (connected && cfg.lastSyncMillis > 0) add(0 to "Desde la última")
                add(7 to "7 días"); add(30 to "30 días"); add(90 to "90 días"); add(365 to "1 año")
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(options) { (d, label) -> FilterChip(selected = from == 0L && days == d, onClick = { days = d; from = 0L }, label = { Text(label) }) }
            }
            DateField(if (from > 0) from else fromMillis()) { from = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Apagar el servidor al terminar", color = Ink, fontSize = 14.sp)
                    Text("Ahorra horas de uso en MetaApi. La próxima sincronización tarda ~1 minuto más.", color = Muted, fontSize = 11.sp)
                }
                Switch(checked = cfg.undeployAfterSync, onCheckedChange = { vm.setUndeploy(it) })
            }
            Button(
                onClick = { vm.connectAndSync(token, login, password, server, fromMillis()); password = "" },
                enabled = !sync.running && token.isNotBlank() && login.isNotBlank() && server.isNotBlank() && (connected || password.isNotBlank()),
                modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)
            ) {
                if (sync.running) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(Icons.Default.CloudDownload, null)
                Spacer(Modifier.width(8.dp))
                Text(if (connected) "Cargar trades de MT5" else "Conectar y cargar trades", fontWeight = FontWeight.Bold)
            }
            sync.status?.let {
                Text(it, color = if (sync.error) Red else if (sync.running) Muted else Green, fontSize = 13.sp)
            }
        }
    }

    if (confirmDisconnect) {
        var removeRemote by remember { mutableStateOf(true) }
        var deleteTrades by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { confirmDisconnect = false }, containerColor = Panel,
            title = { Text("Desconectar MT5") },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(removeRemote, { removeRemote = it }); Text("Borrar la cuenta de MetaApi también", fontSize = 14.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(deleteTrades, { deleteTrades = it }); Text("Eliminar las operaciones importadas de MT5", fontSize = 14.sp)
                    }
                    Text("Tus operaciones manuales no se tocan.", color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { vm.disconnect(removeRemote, deleteTrades); confirmDisconnect = false }) { Text("Desconectar", color = Red) } },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancelar") } })
    }
}

// ---------- 5. Respaldo ----------

@Composable
private fun BackupScreen(vm: TradeViewModel, count: Int, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Backup?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            status = try {
                val json = withContext(Dispatchers.IO) { vm.backupJson() }
                withContext(Dispatchers.IO) {
                    (context.contentResolver.openOutputStream(uri) ?: error("No se pudo abrir el destino."))
                        .bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                }
                "Copia creada: $count operaciones."
            } catch (e: Exception) { "No se pudo crear la copia: ${e.localizedMessage}" }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    val raw = (context.contentResolver.openInputStream(uri) ?: error("No se pudo leer el archivo."))
                        .bufferedReader(Charsets.UTF_8).use { it.readText() }
                    parseBackupJson(raw)
                }
                pending = list
                status = "Copia válida: ${list.trades.size} operaciones y ${list.movements.size} depósitos/retiros."
            } catch (e: Exception) { status = "No se pudo leer la copia: ${e.localizedMessage}" }
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Title("Respaldo", "Guarda o recupera tus operaciones")
        PanelCard {
            Text("Crear copia", color = Ink, fontWeight = FontWeight.Bold)
            Text("Genera un archivo JSON con todas tus operaciones. Puedes guardarlo en Google Drive o en el teléfono.", color = Muted, fontSize = 13.sp)
            Button(onClick = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                exportLauncher.launch("TradeJournal_$stamp.json")
            }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Backup, null); Spacer(Modifier.width(8.dp)); Text("Crear copia de seguridad") }
        }
        PanelCard {
            Text("Restaurar copia", color = Ink, fontWeight = FontWeight.Bold)
            Text("Acepta copias de esta versión y de la versión 1.x. Se reemplazan las operaciones actuales.", color = Muted, fontSize = 13.sp)
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Seleccionar archivo")
            }
        }
        status?.let { PanelCard { Text(it, color = Ink, fontSize = 13.sp) } }
        Text("TradeJournal ${BuildConfig.VERSION_NAME}", color = Muted, fontSize = 11.sp)
    }

    pending?.let { list ->
        AlertDialog(onDismissRequest = { pending = null }, containerColor = Panel,
            title = { Text("¿Restaurar copia?") },
            text = { Text("Se reemplazarán las $count operaciones actuales por las ${list.trades.size} de la copia (más ${list.movements.size} depósitos/retiros). No se puede deshacer.") },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    status = try { vm.restore(list); "Copia restaurada: ${list.trades.size} operaciones." }
                    catch (e: Exception) { "No se pudo restaurar: ${e.localizedMessage}" }
                    pending = null
                }
            }) { Text("Restaurar") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancelar") } })
    }
}

// ---------- Editor ----------

@Composable
private fun TradeEditor(initial: Trade, onDismiss: () -> Unit, onSave: (Trade) -> Unit, onConvert: () -> Unit) {
    var symbol by remember { mutableStateOf(initial.symbol) }
    var amount by remember { mutableStateOf(String.format(Locale.US, "%.2f", abs(initial.pnl))) }
    var isLoss by remember { mutableStateOf(initial.pnl < 0) }
    var comment by remember { mutableStateOf(initial.comment) }
    var date by remember { mutableLongStateOf(initial.dateMillis) }
    var error by remember { mutableStateOf(false) }
    val imported = initial.source == "mt5"

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel,
        title = { Text("Editar operación") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (imported) Text("Importada de MT5. Si la cambias, la próxima sincronización puede volver a ajustar el monto.", color = Muted, fontSize = 12.sp)
                PairPicker(symbol) { symbol = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !isLoss, onClick = { isLoss = false }, label = { Text("Ganancia") }, modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Green.copy(alpha = .15f), selectedLabelColor = Green))
                    FilterChip(selected = isLoss, onClick = { isLoss = true }, label = { Text("Pérdida") }, modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Red.copy(alpha = .15f), selectedLabelColor = Red))
                }
                OutlinedTextField(amount, { amount = cleanAmount(it) }, label = { Text("Monto (USD)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                DateField(date) { date = it }
                OutlinedTextField(comment, { comment = it }, label = { Text("Nota") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                if (error) Text("Revisa el par y el monto.", color = Red, fontSize = 12.sp)
                if (!imported) TextButton(onClick = onConvert) {
                    Icon(Icons.Default.AccountBalanceWallet, null); Spacer(Modifier.width(6.dp))
                    Text(if (initial.pnl >= 0) "Esto fue un depósito, no una ganancia" else "Esto fue un retiro, no una pérdida")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = parseAmount(amount)
                if (symbol.isBlank() || v == null) error = true
                else onSave(initial.copy(symbol = symbol, pnl = if (isLoss) -v else v, comment = comment.trim(), dateMillis = date))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
