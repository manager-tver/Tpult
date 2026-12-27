package com.tohavpn.tpult

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF111827)
private val Muted = Color(0xFF6B7280)
private val Blue = Color(0xFF2563EB)
private val ScreenBackground = Color(0xFFF8FAFC)
private val CardWhite = Color(0xFFFFFFFF)
private val SoftBlue = Color(0xFFDBEAFE)
private val SoftYellow = Color(0xFFFEF3C7)
private val SoftRed = Color(0xFFFEE2E2)
private val DangerRed = Color(0xFFDC2626)

private enum class Screen {
    LIST,
    PAIRING,
    REMOTE,
    ABOUT
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Blue,
                    background = ScreenBackground,
                    surface = CardWhite,
                    onBackground = Ink,
                    onSurface = Ink
                )
            ) {
                // Plain surface: the app opens straight onto the TV list.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ScreenBackground
                ) {
                    TPultApp()
                }
            }
        }
    }
}

@Composable
private fun TPultApp() {
    val context = LocalContext.current

    var screen by remember { mutableStateOf(Screen.LIST) }
    var returnScreen by remember { mutableStateOf(Screen.LIST) }
    var selectedTv by remember { mutableStateOf<TvDevice?>(null) }
    var pairedTv by remember { mutableStateOf<TvDevice?>(TpultPrefs.loadPaired(context)) }
    var scanRestart by remember { mutableStateOf(0) }
    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("6466") }

    val devicesState = remember { mutableStateOf<List<TvDevice>>(emptyList()) }
    val scanningState = remember { mutableStateOf(false) }

    val discovery = remember(context) {
        TvDiscovery(context.applicationContext) { list ->
            devicesState.value = list
            scanningState.value = true
        }
    }

    DisposableEffect(screen, scanRestart, discovery) {
        val activeOnList = screen == Screen.LIST
        if (activeOnList) {
            scanningState.value = false
            discovery.start()
        }
        onDispose {
            if (activeOnList) {
                discovery.stop()
            }
        }
    }

    fun openAbout() {
        returnScreen = screen
        screen = Screen.ABOUT
    }

    fun openPairing(device: TvDevice) {
        selectedTv = device
        screen = Screen.PAIRING
    }

    // System back goes to the previous screen inside the app, not straight out.
    BackHandler(enabled = screen != Screen.LIST) {
        screen = if (screen == Screen.ABOUT) returnScreen else Screen.LIST
    }

    when (screen) {
        Screen.LIST -> {
            AppShell(
                title = "TПульт",
                showBack = false,
                onBack = {},
                onAbout = { openAbout() }
            ) {
                TvListScreen(
                    pairedTv = pairedTv,
                    devices = devicesState.value,
                    isScanning = scanningState.value,
                    manualIp = manualIp,
                    onManualIpChange = { manualIp = it },
                    manualPort = manualPort,
                    onManualPortChange = { manualPort = it },
                    onSelectTv = { openPairing(it) },
                    onOpenPaired = {
                        selectedTv = it
                        screen = Screen.REMOTE
                    },
                    onRescan = {
                        devicesState.value = emptyList()
                        scanningState.value = false
                        scanRestart += 1
                    }
                )
            }
        }

        Screen.PAIRING -> {
            val tv = selectedTv ?: pairedTv
            if (tv == null) {
                AppShell(
                    title = "Сопряжение",
                    showBack = true,
                    onBack = { screen = Screen.LIST },
                    onAbout = { openAbout() }
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Сначала выберите телевизор в списке.", fontSize = 18.sp, color = Ink)
                    }
                }
            } else {
                AppShell(
                    title = "Сопряжение",
                    showBack = true,
                    onBack = { screen = Screen.LIST },
                    onAbout = { openAbout() }
                ) {
                    PairingScreen(
                        tv = tv,
                        onConnected = { device ->
                            TpultPrefs.savePaired(context, device)
                            pairedTv = device
                            selectedTv = device
                            screen = Screen.REMOTE
                        }
                    )
                }
            }
        }

        Screen.REMOTE -> {
            val tv = pairedTv ?: selectedTv
            if (tv == null) {
                AppShell(
                    title = "Пульт",
                    showBack = true,
                    onBack = { screen = Screen.LIST },
                    onAbout = { openAbout() }
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Нет подключённого телевизора.", fontSize = 18.sp, color = Ink)
                    }
                }
            } else {
                AppShell(
                    title = "Пульт",
                    showBack = true,
                    onBack = { screen = Screen.LIST },
                    onAbout = { openAbout() }
                ) {
                    RemoteScreen(
                        tv = tv,
                        onForget = {
                            TpultPrefs.clearPaired(context)
                            pairedTv = null
                            selectedTv = null
                            screen = Screen.LIST
                        }
                    )
                }
            }
        }

        Screen.ABOUT -> {
            AppShell(
                title = "О приложении",
                showBack = true,
                onBack = { screen = returnScreen },
                onAbout = {},
                showAbout = false
            ) {
                AboutScreen(
                    onBackToList = { screen = Screen.LIST }
                )
            }
        }
    }
}

/** Simple top bar + content + TohaVpn footer on every screen. */
@Composable
private fun AppShell(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    onAbout: () -> Unit,
    showAbout: Boolean = true,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        Surface(color = Ink, shadowElevation = 4.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBack) {
                    TextButton(onClick = onBack) {
                        Text("← Назад", color = Color.White, fontSize = 16.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.width(86.dp))
                }
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                if (showAbout) {
                    TextButton(onClick = onAbout) {
                        Text("О приложении", color = Color.White, fontSize = 14.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.width(86.dp))
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            content()
        }

        BrandFooter()
    }
}

/** TohaVpn block shown at the bottom of every screen. */
@Composable
private fun BrandFooter() {
    Surface(color = CardWhite, shadowElevation = 2.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(R.drawable.logo_tohavpn),
                contentDescription = "Логотип TohaVpn",
                modifier = Modifier.size(36.dp).clip(CircleShape)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "TohaVpn создаёт сайты и приложения",
                color = Muted,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun TvListScreen(
    pairedTv: TvDevice?,
    devices: List<TvDevice>,
    isScanning: Boolean,
    manualIp: String,
    onManualIpChange: (String) -> Unit,
    manualPort: String,
    onManualPortChange: (String) -> Unit,
    onSelectTv: (TvDevice) -> Unit,
    onOpenPaired: (TvDevice) -> Unit,
    onRescan: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Text("TПульт", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "Пульт для телевизора Android TV / Google TV в той же Wi-Fi",
            fontSize = 16.sp,
            color = Muted
        )
        Spacer(modifier = Modifier.height(20.dp))

        if (pairedTv != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CardWhite,
                shadowElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Ваш телевизор", fontSize = 14.sp, color = Muted)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(pairedTv.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("${pairedTv.host}:${pairedTv.port}", fontSize = 14.sp, color = Muted)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { onOpenPaired(pairedTv) },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Открыть пульт", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }

        Text("Телевизоры рядом", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isScanning) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 3.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text("Идёт поиск в локальной сети…", fontSize = 15.sp, color = Muted)
            } else {
                Text("Нажмите «Сканировать снова», чтобы начать поиск.", fontSize = 15.sp, color = Muted)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onRescan,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Сканировать снова", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(modifier = Modifier.height(16.dp))

        if (devices.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SoftYellow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        "Телевизор пока не найден.",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Проверьте Wi-Fi: телефон и ТВ должны быть в одной сети, а ТВ должен быть включён.",
                        fontSize = 15.sp,
                        color = Ink
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Поддерживаются Android TV и Google TV в той же Wi-Fi.",
                        fontSize = 15.sp,
                        color = Ink
                    )
                }
            }
        } else {
            devices.forEach { device ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CardWhite,
                    shadowElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth().clickable { onSelectTv(device) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(SoftBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("TV", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Blue)
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                device.name,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Ink
                            )
                            Text("${device.host}:${device.port}", fontSize = 14.sp, color = Muted)
                        }
                        Text("Код ›", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Blue)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Или подключиться по IP", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "Если телевизор не находится сам, откройте на ТВ настройки сети, посмотрите его IP и введите здесь.",
            fontSize = 15.sp,
            color = Muted
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = manualIp,
            onValueChange = onManualIpChange,
            label = { Text("IP телевизора, например 192.168.1.42") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = manualPort,
            onValueChange = onManualPortChange,
            label = { Text("Порт") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = {
                val ip = manualIp.trim()
                val port = manualPort.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 6466
                onSelectTv(TvDevice(name = "Android TV ($ip)", host = ip, port = port))
            },
            enabled = manualIp.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Подключить по IP", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(modifier = Modifier.height(24.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardWhite,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Что нужно для подключения", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(modifier = Modifier.height(8.dp))
                Text("• Телевизор включён и находится в той же Wi-Fi, что и телефон.", fontSize = 15.sp, color = Ink)
                Text("• На телевизоре разрешено сопряжение пульта.", fontSize = 15.sp, color = Ink)
                Text("• Код вводится только с экрана ТВ — чужой телевизор без этого кода не подключится.", fontSize = 15.sp, color = Ink)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PairingScreen(
    tv: TvDevice,
    onConnected: (TvDevice) -> Unit
) {
    val scope = rememberCoroutineScope()
    var code by remember(tv) { mutableStateOf("") }
    var isBusy by remember(tv) { mutableStateOf(false) }
    var errorText by remember(tv) { mutableStateOf<String?>(null) }
    var infoText by remember(tv) { mutableStateOf<String?>(null) }

    fun requestCodeOnTv() {
        if (isBusy) return
        isBusy = true
        errorText = null
        infoText = "Запрашиваем код на ТВ…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { TvRemoteClient(tv).requestPairingCode() }
            isBusy = false
            if (outcome.success) {
                infoText = outcome.message
                errorText = null
            } else {
                infoText = null
                errorText = outcome.message
            }
        }
    }

    fun connectWithCode() {
        if (isBusy) return
        val entered = code.trim()
        if (entered.length < 4) {
            errorText = "Введите код с экрана ТВ — не меньше 4 цифр."
            infoText = null
            return
        }
        isBusy = true
        errorText = null
        infoText = "Подключение к ТВ…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { TvRemoteClient(tv).pair(entered) }
            if (outcome.success) {
                isBusy = false
                onConnected(tv)
            } else {
                isBusy = false
                infoText = null
                errorText = outcome.message
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Text("Подключение к ТВ", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(modifier = Modifier.height(8.dp))
        Text(tv.name, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Text("${tv.host}:${tv.port}", fontSize = 15.sp, color = Muted)
        Spacer(modifier = Modifier.height(18.dp))

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = SoftBlue,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Код только с экрана ТВ", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "1. Дождитесь кода на экране телевизора (или нажмите кнопку ниже, чтобы ТВ показал код).\n" +
                        "2. Введите этот код здесь.\n" +
                        "3. Нажмите «Подключить с кодом».\n" +
                        "Без кода с экрана ТВ подключение не выполняется.",
                    fontSize = 15.sp,
                    color = Ink
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))

        OutlinedButton(
            onClick = { requestCodeOnTv() },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Сначала показать код на ТВ", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(8) },
            label = { Text("Код с экрана ТВ") },
            placeholder = { Text("0000") },
            singleLine = true,
            enabled = !isBusy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().height(68.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (isBusy) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text("Подключение к ТВ…", fontSize = 16.sp, color = Muted)
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        val info = infoText
        if (info != null) {
            Text(info, fontSize = 15.sp, color = Blue)
            Spacer(modifier = Modifier.height(12.dp))
        }

        val error = errorText
        if (error != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SoftRed,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(error, fontSize = 15.sp, color = Ink, modifier = Modifier.padding(14.dp))
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        Button(
            onClick = { connectWithCode() },
            enabled = !isBusy && code.trim().length >= 4,
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Подключить с кодом", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            "Поддерживаются Android TV и Google TV в той же Wi-Fi.",
            fontSize = 14.sp,
            color = Muted,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RemoteScreen(
    tv: TvDevice,
    onForget: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var status by remember(tv) { mutableStateOf("Подключено: " + tv.name) }
    var isSending by remember(tv) { mutableStateOf(false) }
    var showForgetDialog by remember(tv) { mutableStateOf(false) }

    fun send(label: String, keyCode: Int, keyIdentifier: Int = 0) {
        if (isSending) return
        isSending = true
        status = "Отправка: $label…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { TvRemoteClient(tv).sendKey(keyCode, keyIdentifier) }
            isSending = false
            status = if (outcome.success) "Отправлено: $label" else outcome.message
        }
    }

    if (showForgetDialog) {
        AlertDialog(
            onDismissRequest = { showForgetDialog = false },
            title = { Text("Забыть этот ТВ?") },
            text = { Text("Телевизор ${tv.name} будет убран из приложения. Подключение с кодом понадобится снова.") },
            confirmButton = {
                TextButton(onClick = {
                    showForgetDialog = false
                    onForget()
                }) {
                    Text("Забыть")
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgetDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(tv.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(4.dp))
        Text("${tv.host}:${tv.port} • та же Wi-Fi", fontSize = 14.sp, color = Muted, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(14.dp))

        Surface(shape = RoundedCornerShape(14.dp), color = SoftBlue, modifier = Modifier.fillMaxWidth()) {
            Text(
                status,
                fontSize = 15.sp,
                color = Ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            BigRemoteButton(
                mainText = "Питание",
                textColor = DangerRed,
                modifier = Modifier.weight(1f).height(72.dp),
                onClick = { send("Питание", 11, 0) }
            )
            Spacer(modifier = Modifier.width(10.dp))
            BigRemoteButton(
                mainText = "Домой",
                textColor = Ink,
                modifier = Modifier.weight(1f).height(72.dp),
                onClick = { send("Домой", 1, 0) }
            )
            Spacer(modifier = Modifier.width(10.dp))
            BigRemoteButton(
                mainText = "Назад",
                textColor = Ink,
                modifier = Modifier.weight(1f).height(72.dp),
                onClick = { send("Назад", 2, 0) }
            )
        }
        Spacer(modifier = Modifier.height(26.dp))

        // D-pad: big finger-friendly buttons.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                Spacer(modifier = Modifier.size(76.dp))
                BigRemoteButton(
                    mainText = "▲",
                    subText = "Вверх",
                    textColor = Ink,
                    modifier = Modifier.size(76.dp),
                    onClick = { send("Вверх", 3, 3) }
                )
                Spacer(modifier = Modifier.size(76.dp))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BigRemoteButton(
                    mainText = "◀",
                    subText = "Влево",
                    textColor = Ink,
                    modifier = Modifier.size(76.dp),
                    onClick = { send("Влево", 5, 1) }
                )
                Spacer(modifier = Modifier.width(8.dp))
                BigRemoteButton(
                    mainText = "OK",
                    textColor = Color.White,
                    containerColor = Blue,
                    isCircle = true,
                    modifier = Modifier.size(92.dp),
                    onClick = { send("OK", 7, 5) }
                )
                Spacer(modifier = Modifier.width(8.dp))
                BigRemoteButton(
                    mainText = "▶",
                    subText = "Вправо",
                    textColor = Ink,
                    modifier = Modifier.size(76.dp),
                    onClick = { send("Вправо", 6, 2) }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row {
                Spacer(modifier = Modifier.size(76.dp))
                BigRemoteButton(
                    mainText = "▼",
                    subText = "Вниз",
                    textColor = Ink,
                    modifier = Modifier.size(76.dp),
                    onClick = { send("Вниз", 4, 4) }
                )
                Spacer(modifier = Modifier.size(76.dp))
            }
        }

        Spacer(modifier = Modifier.height(28.dp))
        Text("Громкость", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(modifier = Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            BigRemoteButton(
                mainText = "−",
                subText = "Тише",
                textColor = Ink,
                modifier = Modifier.weight(1f).height(84.dp),
                onClick = { send("Громкость −", 9, 0) }
            )
            Spacer(modifier = Modifier.width(10.dp))
            BigRemoteButton(
                mainText = "Без звука",
                textColor = Ink,
                modifier = Modifier.weight(1f).height(84.dp),
                onClick = { send("Без звука", 10, 0) }
            )
            Spacer(modifier = Modifier.width(10.dp))
            BigRemoteButton(
                mainText = "+",
                subText = "Громче",
                textColor = Ink,
                modifier = Modifier.weight(1f).height(84.dp),
                onClick = { send("Громкость +", 8, 0) }
            )
        }

        Spacer(modifier = Modifier.height(28.dp))
        OutlinedButton(
            onClick = { showForgetDialog = true },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Забыть этот ТВ", fontSize = 16.sp, color = DangerRed)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun BigRemoteButton(
    mainText: String,
    subText: String? = null,
    textColor: Color,
    containerColor: Color = CardWhite,
    isCircle: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = if (isCircle) CircleShape else RoundedCornerShape(18.dp),
        color = containerColor,
        shadowElevation = 3.dp,
        modifier = modifier.clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    mainText,
                    fontSize = if (subText == null) 19.sp else 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                    textAlign = TextAlign.Center
                )
                if (subText != null) {
                    Text(subText, fontSize = 12.sp, color = Muted, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun AboutScreen(onBackToList: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.logo_tohavpn),
            contentDescription = "Логотип TohaVpn",
            modifier = Modifier.size(140.dp).clip(CircleShape)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text("TПульт", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "Пульт для Android TV и Google TV\nв той же Wi-Fi",
            fontSize = 16.sp,
            color = Muted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(22.dp))

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardWhite,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Что умеет", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(modifier = Modifier.height(8.dp))
                Text("• Находит телевизоры Android TV / Google TV в локальной Wi-Fi.", fontSize = 15.sp, color = Ink)
                Text("• Подключается только по коду с экрана ТВ.", fontSize = 15.sp, color = Ink)
                Text("• Громкость +, громкость −, без звука, вверх, вниз, влево, вправо, OK, назад, домой и питание, если ТВ это поддерживает.", fontSize = 15.sp, color = Ink)
                Text("• Без аккаунтов и серверов — работает только в вашей домашней сети.", fontSize = 15.sp, color = Ink)
            }
        }
        Spacer(modifier = Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = SoftYellow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Важно", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Поддерживаются Android TV и Google TV в той же Wi-Fi.",
                    fontSize = 15.sp,
                    color = Ink
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Если телевизор не Android TV и не Google TV (например, Samsung или LG без Android TV), этот пульт к нему не подключится. Телевизор не найден? Проверьте Wi-Fi: телефон и ТВ должны быть в одной сети.",
                    fontSize = 15.sp,
                    color = Ink
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))

        Image(
            painter = painterResource(R.drawable.logo_tohavpn),
            contentDescription = "Логотип TohaVpn",
            modifier = Modifier.size(72.dp).clip(CircleShape)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            "TohaVpn создаёт сайты и приложения",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = Ink,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text("Версия 1.0", fontSize = 14.sp, color = Muted)
        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = onBackToList,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("К списку телевизоров", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
