package br.com.universalremote

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import br.com.universalremote.core.*
import br.com.universalremote.hardware.IrBrand
import br.com.universalremote.hardware.IrKey
import br.com.universalremote.hardware.UniversalIrController
import br.com.universalremote.network.KnownTvApps
import br.com.universalremote.network.TvApp
import br.com.universalremote.ui.TouchpadSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Authentic Fire TV OLED Palette
private val BlackBackground = Color(0xFF101010)
private val SurfaceCard = Color(0xFF1E1E1E)
private val DPadQuadrant = Color(0xFF262626)
private val DPadCenter = Color(0xFF242424)
private val FireTvCyan = Color(0xFF00A8E1)
private val TextWhite = Color(0xFFF5F5F5)
private val TextMuted = Color(0xFF8E8E93)
private val BorderDark = Color(0xFF161616)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val model = ViewModelProvider(this)[RemoteViewModel::class.java]
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = FireTvCyan,
                    onPrimary = Color.Black,
                    background = BlackBackground,
                    surface = SurfaceCard,
                    surfaceVariant = Color(0xFF282828)
                )
            ) {
                MainAppScreen(model)
            }
        }
    }
}

enum class NavTab { REMOTE, APPS, DEVICES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainAppScreen(model: RemoteViewModel) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val settings = model.settings

    val irController = remember { UniversalIrController(context) }
    val hasIrEmitter = remember { irController.hasEmitter }
    val isPaired = state.stage in setOf(Stage.READY, Stage.CONFIRMED)

    // Smart initial tab: if user has IR or paired Wi-Fi TV, go to Remote. Otherwise, search devices.
    var currentTab by remember {
        mutableStateOf(
            if (hasIrEmitter || isPaired) NavTab.REMOTE else NavTab.DEVICES
        )
    }
    var vibrationOn by remember { mutableStateOf(settings.vibrationEnabled) }
    var touchpadMode by remember { mutableStateOf(settings.touchpadMode) }
    var showMoreModal by remember { mutableStateOf(false) }
    var showKeyboardDialog by remember { mutableStateOf(false) }
    var keyboardText by remember { mutableStateOf("") }

    var selectedBrand by rememberSaveable {
        mutableStateOf(
            runCatching { IrBrand.valueOf(settings.activeIrBrand) }.getOrDefault(IrBrand.TOSHIBA)
        )
    }

    LaunchedEffect(state.selected) {
        val sel = state.selected
        if (sel != null) {
            val detected = when {
                sel.model?.contains("C350", true) == true || sel.name.contains("toshiba", true) || sel.system == "toshiba" || sel.system == "vidaa" -> IrBrand.TOSHIBA
                sel.name.contains("tcl", true) || sel.system == "tcl" -> IrBrand.TCL
                sel.name.contains("samsung", true) -> IrBrand.SAMSUNG
                sel.name.contains("lg", true) -> IrBrand.LG
                sel.name.contains("sony", true) -> IrBrand.SONY
                sel.name.contains("roku", true) || sel.system == "roku" -> IrBrand.ROKU
                else -> null
            }
            if (detected != null) {
                selectedBrand = detected
                settings.activeIrBrand = detected.name
            }
        }
    }

    LaunchedEffect(state.stage) {
        if (state.stage in setOf(Stage.READY, Stage.CONFIRMED)) {
            currentTab = NavTab.REMOTE
        }
    }

    LaunchedEffect(state.message) {
        if (state.stage in setOf(Stage.READY, Stage.CONFIRMED) &&
            (state.message.contains("não respondeu", ignoreCase = true) ||
             state.message.contains("não suportada", ignoreCase = true) ||
             state.message.contains("não disponibilizou", ignoreCase = true))) {
            Toast.makeText(context, state.message, Toast.LENGTH_SHORT).show()
        }
    }

    val vibrator = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    // Precise mechanical haptic click (12ms) with fallback to platform feedback
    val triggerHaptic = {
        if (vibrationOn) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(12)
                }
            } catch (_: Exception) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }

    // Non-blocking async handlers: Haptic & UI update in 0ms, IR/network in background
    val handleVolumeUp: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.VOL_UP)
            }
            if (isPaired) {
                model.send(TestKey.VOLUME_UP)
            }
        }
    }
    val handleVolumeDown: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.VOL_DOWN)
            }
            if (isPaired) {
                model.send(TestKey.VOLUME_DOWN)
            }
        }
    }
    val handleMute: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.MUTE)
            }
            if (isPaired) {
                model.send(TestKey.MUTE)
            }
        }
    }
    val handleTvPower: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            // Em modo hibrido, dispara IR E Wi-Fi para garantia total de ligar/acordar a TV
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.POWER)
            }
            if (isPaired) {
                model.wakeDevice()
            }
        }
    }
    val handleInputSource: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.INPUT_SOURCE)
            }
            if (isPaired) {
                model.send(TestKey.HOME)
            }
        }
    }
    val handleChannelUp: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.CH_UP)
            }
        }
    }
    val handleChannelDown: () -> Unit = {
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (hasIrEmitter) {
                irController.sendKey(selectedBrand, IrKey.CH_DOWN)
            }
        }
    }
    val handleSelectBrand: (IrBrand) -> Unit = { brand ->
        selectedBrand = brand
        settings.activeIrBrand = brand.name
        triggerHaptic()
    }

    val handleRemoteKey: (TestKey) -> Unit = { key ->
        triggerHaptic()
        scope.launch(Dispatchers.Default) {
            if (isPaired) {
                // TV Smart pareada no Wi-Fi: navega com conexao digital (evita duplicacao de comandos)
                model.send(key)
            } else if (hasIrEmitter) {
                // TV nao-smart ou desconectada: navega 100% via sensor Infravermelho
                val irKey = when (key) {
                    TestKey.UP -> IrKey.UP
                    TestKey.DOWN -> IrKey.DOWN
                    TestKey.LEFT -> IrKey.LEFT
                    TestKey.RIGHT -> IrKey.RIGHT
                    TestKey.SELECT -> IrKey.OK
                    TestKey.BACK -> IrKey.BACK
                    TestKey.HOME -> IrKey.HOME
                    TestKey.MENU -> IrKey.MENU
                    TestKey.VOLUME_UP -> IrKey.VOL_UP
                    TestKey.VOLUME_DOWN -> IrKey.VOL_DOWN
                    TestKey.MUTE -> IrKey.MUTE
                    TestKey.SLEEP -> IrKey.POWER
                    else -> null
                }
                if (irKey != null) {
                    irController.sendKey(selectedBrand, irKey)
                }
            }
        }
    }

    // Voice recognition launcher
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                Toast.makeText(context, "Buscando: $spoken", Toast.LENGTH_SHORT).show()
                val matchedApp = KnownTvApps.list.firstOrNull { spoken.contains(it.name, ignoreCase = true) }
                if (matchedApp != null) {
                    model.launchApp(matchedApp.appId)
                } else {
                    model.send(TestKey.SELECT)
                }
            }
        }
    }

    Scaffold(
        containerColor = BlackBackground,
        bottomBar = {
            Surface(
                color = Color(0xFF181818),
                modifier = Modifier.fillMaxWidth().height(68.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF242424))
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TabItem(
                        iconRes = R.drawable.ic_tab_remote,
                        label = "Controle",
                        selected = currentTab == NavTab.REMOTE,
                        onClick = { triggerHaptic(); currentTab = NavTab.REMOTE }
                    )
                    TabItem(
                        iconRes = R.drawable.ic_tab_apps,
                        label = "Apps",
                        selected = currentTab == NavTab.APPS,
                        onClick = { triggerHaptic(); currentTab = NavTab.APPS }
                    )
                    TabItem(
                        iconRes = R.drawable.ic_tab_settings,
                        label = "Aparelhos",
                        selected = currentTab == NavTab.DEVICES,
                        onClick = { triggerHaptic(); currentTab = NavTab.DEVICES }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (currentTab == NavTab.DEVICES) {
                // Connection & Pairing Flow
                DeviceSetupScreen(
                    state = state,
                    search = { triggerHaptic(); model.search() },
                    select = { device ->
                        triggerHaptic()
                        model.select(device)
                        Toast.makeText(context, "Conectando à ${device.name}...", Toast.LENGTH_SHORT).show()
                    },
                    verify = { pin -> triggerHaptic(); model.verify(pin) },
                    forget = { triggerHaptic(); model.forget() },
                    isPaired = isPaired,
                    onBackToRemote = { currentTab = NavTab.REMOTE },
                    onConnectDirect = { ip ->
                        triggerHaptic()
                        model.connectDirect(ip)
                        Toast.makeText(context, "Conectando ao IP $ip...", Toast.LENGTH_SHORT).show()
                    }
                )
            } else if (currentTab == NavTab.APPS) {
                // Apps Drawer Screen
                val appsList by model.apps.collectAsState()
                AppsGridScreen(
                    apps = appsList,
                    onLaunch = { app ->
                        triggerHaptic()
                        model.launchApp(app.appId)
                        Toast.makeText(context, "Abrindo ${app.name}...", Toast.LENGTH_SHORT).show()
                    },
                    onRefresh = {
                        triggerHaptic()
                        model.refreshApps()
                        Toast.makeText(context, "Buscando apps da TV...", Toast.LENGTH_SHORT).show()
                    }
                )
            } else {
                // Official Remote Screen (IR Universal + Wi-Fi)
                OfficialRemoteScreen(
                    state = state,
                    touchpadMode = touchpadMode,
                    hasIrEmitter = hasIrEmitter,
                    selectedBrand = selectedBrand,
                    onSelectBrand = handleSelectBrand,
                    send = handleRemoteKey,
                    wake = {
                        triggerHaptic()
                        if (isPaired) {
                            model.toggleSleepOrWake()
                        } else if (hasIrEmitter) {
                            irController.sendKey(selectedBrand, IrKey.POWER)
                        }
                        Toast.makeText(context, "Despertar / Repouso...", Toast.LENGTH_SHORT).show()
                    },
                    onVolumeUp = handleVolumeUp,
                    onVolumeDown = handleVolumeDown,
                    onMute = handleMute,
                    onTvPower = handleTvPower,
                    onInputSource = handleInputSource,
                    onChannelUp = handleChannelUp,
                    onChannelDown = handleChannelDown,
                    onOpenMore = { triggerHaptic(); showMoreModal = true },
                    onOpenKeyboard = { triggerHaptic(); showKeyboardDialog = true },
                    onOpenVoice = {
                        triggerHaptic()
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale o que deseja buscar ou abrir...")
                        }
                        try {
                            voiceLauncher.launch(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, "Reconhecimento de voz indisponível", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenApps = { triggerHaptic(); currentTab = NavTab.APPS },
                    onOpenDevices = { triggerHaptic(); currentTab = NavTab.DEVICES },
                    confirm = { triggerHaptic(); model.confirm() },
                    triggerHaptic = triggerHaptic
                )
            }
        }
    }

    // Modal de Opções ("More" Sheet do Screenshot 3)
    if (showMoreModal) {
        ModalBottomSheet(
            onDismissRequest = { showMoreModal = false },
            containerColor = Color(0xFF1E1E1E),
            scrimColor = Color.Black.copy(alpha = 0.6f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Mais opções", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TextWhite)

                // Touchpad Toggle
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        touchpadMode = !touchpadMode
                        settings.touchpadMode = touchpadMode
                        triggerHaptic()
                    },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Touchpad (Controle por Arraste)", color = TextWhite, fontWeight = FontWeight.SemiBold)
                        Text("Navegue deslizando o dedo pela superfície", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                    Switch(
                        checked = touchpadMode,
                        onCheckedChange = {
                            touchpadMode = it
                            settings.touchpadMode = it
                            triggerHaptic()
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = FireTvCyan, checkedTrackColor = FireTvCyan.copy(alpha = 0.5f))
                    )
                }

                HorizontalDivider(color = Color(0xFF2C2C2C))

                // Vibration Toggle
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        vibrationOn = !vibrationOn
                        settings.vibrationEnabled = vibrationOn
                        triggerHaptic()
                    },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Vibração", color = TextWhite, fontWeight = FontWeight.SemiBold)
                        Text("Feedback tátil suave ao tocar nas teclas", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                    Switch(
                        checked = vibrationOn,
                        onCheckedChange = {
                            vibrationOn = it
                            settings.vibrationEnabled = it
                            triggerHaptic()
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = FireTvCyan, checkedTrackColor = FireTvCyan.copy(alpha = 0.5f))
                    )
                }

                HorizontalDivider(color = Color(0xFF2C2C2C))

                // Wake TV Button
                Button(
                    onClick = {
                        triggerHaptic()
                        model.wakeDevice()
                        showMoreModal = false
                        Toast.makeText(context, "Sinal de despertar enviado para a TV", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2A2A2A)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("Acordar Smart TV (Tirar do repouso)", color = TextWhite)
                }

                HorizontalDivider(color = Color(0xFF2C2C2C))

                // Brand Selector for Universal IR Control
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Marca da TV (Infravermelho)", color = TextWhite, fontWeight = FontWeight.SemiBold)
                    Text("Selecione a marca da TV que você está apontando o celular:", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    
                    var expandedBrandMenu by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { expandedBrandMenu = true },
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, FireTvCyan),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Marca: ${selectedBrand.displayName}", color = TextWhite, fontWeight = FontWeight.Bold)
                                Text("▼", color = FireTvCyan)
                            }
                        }
                        DropdownMenu(
                            expanded = expandedBrandMenu,
                            onDismissRequest = { expandedBrandMenu = false },
                            modifier = Modifier.background(Color(0xFF1E1E1E))
                        ) {
                            IrBrand.entries.forEach { brand ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = brand.displayName,
                                            color = if (brand == selectedBrand) FireTvCyan else TextWhite,
                                            fontWeight = if (brand == selectedBrand) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        triggerHaptic()
                                        selectedBrand = brand
                                        settings.activeIrBrand = brand.name
                                        expandedBrandMenu = false
                                        Toast.makeText(context, "Controle configurado para: ${brand.displayName}", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF2C2C2C))

                // Samsung TV / IR / HDMI-CEC Info
                Surface(
                    color = Color(0xFF141416),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF242428)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (hasIrEmitter) "Emissor IR Ativo: ${selectedBrand.displayName}" else "Volume da TV e HDMI-CEC",
                            color = FireTvCyan,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (hasIrEmitter)
                                "Seu celular Xiaomi está emitindo sinais de infravermelho no protocolo oficial da ${selectedBrand.displayName}. Aponte o topo do celular para a TV para ligar/desligar, mudar volume ou trocar entradas (HDMI)."
                            else
                                "Para controlar o volume de TVs antigas sem infravermelho, ative o HDMI-CEC nas opções da TV.",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Forget / Disconnect
                OutlinedButton(
                    onClick = {
                        triggerHaptic()
                        model.forget()
                        showMoreModal = false
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("Desconectar aparelho", color = Color(0xFFEF4444))
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Keyboard Text Input Dialog
    if (showKeyboardDialog) {
        AlertDialog(
            onDismissRequest = { showKeyboardDialog = false },
            containerColor = Color(0xFF1E1E1E),
            title = { Text("Digitar na TV", color = TextWhite, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = keyboardText,
                    onValueChange = { keyboardText = it },
                    placeholder = { Text("Digite para buscar ou preencher...", color = TextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        focusedBorderColor = FireTvCyan
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        triggerHaptic()
                        showKeyboardDialog = false
                        keyboardText = ""
                        model.send(TestKey.SELECT)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan)
                ) {
                    Text("Enviar", color = Color.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeyboardDialog = false }) {
                    Text("Cancelar", color = TextMuted)
                }
            }
        )
    }

    // Automatic PIN Dialog when TV requests pairing code
    if (state.stage in setOf(Stage.PIN, Stage.REJECTED)) {
        var pinInput by rememberSaveable(state.selected?.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { /* Don't dismiss without entering or cancelling */ },
            containerColor = Color(0xFF1E1E1E),
            title = {
                Text(
                    if (state.stage == Stage.REJECTED) "PIN Recusado — Tente Novamente" else "Código de Pareamento da TV",
                    color = TextWhite,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        "Digite os 4 números exibidos na tela da sua TV ${state.selected?.name ?: ""}:",
                        color = TextMuted,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            val clean = it.filter { c -> c.isDigit() }.take(4)
                            pinInput = clean
                            if (clean.length == 4 && !state.busy) {
                                triggerHaptic()
                                model.verify(clean)
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        placeholder = { Text("Ex: 1234", color = TextMuted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextWhite,
                            unfocusedTextColor = TextWhite,
                            focusedBorderColor = FireTvCyan,
                            unfocusedBorderColor = Color(0xFF444444)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pinInput.length == 4) {
                            triggerHaptic()
                            model.verify(pinInput)
                        }
                    },
                    enabled = pinInput.length == 4 && !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan)
                ) {
                    Text(if (state.busy) "Conectando..." else "Conectar", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { model.forget() }) {
                    Text("Cancelar", color = TextMuted)
                }
            }
        )
    }
}

// -------------------------------------------------------------
// Official Fire TV Remote Control Screen (Screenshot 2 Match)
// -------------------------------------------------------------
@Composable
private fun OfficialRemoteScreen(
    state: RemoteState,
    touchpadMode: Boolean,
    hasIrEmitter: Boolean,
    selectedBrand: IrBrand,
    onSelectBrand: (IrBrand) -> Unit,
    send: (TestKey) -> Unit,
    wake: () -> Unit,
    onVolumeUp: () -> Unit,
    onVolumeDown: () -> Unit,
    onMute: () -> Unit,
    onTvPower: () -> Unit,
    onInputSource: () -> Unit,
    onChannelUp: () -> Unit,
    onChannelDown: () -> Unit,
    onOpenMore: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenDevices: () -> Unit,
    confirm: () -> Unit,
    triggerHaptic: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Header Bar: Device name in Cyan + Brand Selector + TV Power Button
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable { onOpenDevices() }
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_remote),
                    contentDescription = null,
                    tint = FireTvCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = state.selected?.name ?: (if (hasIrEmitter) "Universal IR" else "Controle TV"),
                    color = FireTvCyan,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 130.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Brand Selector Dropdown Pill
                var showBrandMenu by remember { mutableStateOf(false) }
                Box {
                    Surface(
                        onClick = { showBrandMenu = true },
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF1E293B),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155)),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "📺 ${selectedBrand.displayName}",
                                color = FireTvCyan,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "▼",
                                color = FireTvCyan,
                                fontSize = 10.sp
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showBrandMenu,
                        onDismissRequest = { showBrandMenu = false },
                        containerColor = Color(0xFF1E1E1E)
                    ) {
                        IrBrand.values().forEach { brand ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = brand.displayName,
                                            fontWeight = if (brand == selectedBrand) FontWeight.Bold else FontWeight.Normal,
                                            color = if (brand == selectedBrand) FireTvCyan else TextWhite
                                        )
                                        Text(
                                            text = brand.protocol,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextMuted
                                        )
                                    }
                                },
                                onClick = {
                                    onSelectBrand(brand)
                                    showBrandMenu = false
                                }
                            )
                        }
                    }
                }

                // TV Power Button (IR / CEC)
                Surface(
                    onClick = onTvPower,
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF3B1818),
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFDC2626)),
                    modifier = Modifier.height(36.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_power),
                            contentDescription = "Ligar ou Desligar TV",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Ligar",
                            color = Color(0xFFFCA5A5),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // Prominent Status & IR Instructions Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF18181B),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (hasIrEmitter) Color(0xFF2E7D32) else Color(0xFF3F3F46)),
            modifier = Modifier.fillMaxWidth().clickable { onOpenDevices() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (hasIrEmitter) "🔴 Modo Infravermelho Ativo (${selectedBrand.displayName})" else "⚠️ Sem sensor infravermelho no celular",
                        color = if (hasIrEmitter) Color(0xFF4ADE80) else Color(0xFFFBBF24),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (hasIrEmitter)
                            "Aponte o topo do celular para a TV (funciona direto, sem precisar de Wi-Fi)."
                        else
                            "Conecte o celular na mesma rede Wi-Fi da TV para comandar.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp
                    )
                    if (state.selected != null) {
                        Text(
                            text = "Wi-Fi: ${state.selected.name} (${state.selected.host})",
                            color = FireTvCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                TextButton(onClick = onOpenDevices) {
                    Text(if (state.selected == null) "Buscar Wi-Fi" else "Trocar TV", color = FireTvCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(2.dp))

        // Center: D-Pad Wheel OR Touchpad Surface
        if (touchpadMode) {
            TouchpadSurface(
                onSend = send,
                onHaptic = triggerHaptic,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        } else {
            SegmentedFireTvDPad(send = send, triggerHaptic = triggerHaptic)
        }

        Spacer(Modifier.height(6.dp))

        // Mid Action Bar: Sleep | Keyboard | Mic (Cyan Circle) | Apps | More
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionRoundButton(R.drawable.ic_power, "Ligar / Desligar TV", onClick = onTvPower)
            ActionRoundButton(R.drawable.ic_keyboard, "Teclado", onClick = onOpenKeyboard)
            // Big Cyan Voice Button (Screenshot 2 exact style)
            Surface(
                onClick = onOpenVoice,
                shape = CircleShape,
                color = FireTvCyan,
                contentColor = Color.Black,
                modifier = Modifier.size(54.dp).shadow(8.dp, CircleShape)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = "Comando de voz",
                        tint = Color.Black,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            ActionRoundButton(R.drawable.ic_apps_grid, "Lista de Apps", onClick = onOpenApps)
            ActionRoundButton(R.drawable.ic_more_dots, "Mais Opções", onClick = onOpenMore)
        }

        HorizontalDivider(color = Color(0xFF222222), thickness = 1.dp, modifier = Modifier.padding(horizontal = 12.dp))

        // Lower Grid Row 1: Back | Home | Menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleRemoteKey(R.drawable.ic_back, "Voltar") { send(TestKey.BACK) }
            CircleRemoteKey(R.drawable.ic_home, "Início") { send(TestKey.HOME) }
            CircleRemoteKey(R.drawable.ic_menu, "Menu") { send(TestKey.MENU) }
        }

        // Lower Grid Row 2: Rewind | Play/Pause | Fast Forward
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleRemoteKey(R.drawable.ic_rewind, "Retroceder") { send(TestKey.REWIND) }
            CircleRemoteKey(R.drawable.ic_play_pause, "Play/Pause") { send(TestKey.PLAY_PAUSE) }
            CircleRemoteKey(R.drawable.ic_fast_forward, "Avançar") { send(TestKey.FAST_FORWARD) }
        }

        // Volume and TV Secondary Controls Bar
        Surface(
            color = Color(0xFF1C1C1E),
            shape = RoundedCornerShape(22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2A2A2E)),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Volume Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onVolumeDown) {
                        Icon(painterResource(R.drawable.ic_volume_down), "Vol -", tint = TextWhite, modifier = Modifier.size(24.dp))
                    }
                    IconButton(onClick = onMute) {
                        Icon(painterResource(R.drawable.ic_volume_mute), "Mudo", tint = TextWhite, modifier = Modifier.size(24.dp))
                    }
                    IconButton(onClick = onVolumeUp) {
                        Icon(painterResource(R.drawable.ic_volume_up), "Vol +", tint = TextWhite, modifier = Modifier.size(24.dp))
                    }
                }

                // TV Secondary Controls: Input / HDMI, Channel -, Channel +
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onInputSource,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333333)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Entrada / HDMI", fontSize = 11.sp)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onChannelDown,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333333)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("CH -", fontSize = 11.sp)
                        }

                        OutlinedButton(
                            onClick = onChannelUp,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333333)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("CH +", fontSize = 11.sp)
                        }
                    }
                }

                Text(
                    text = if (hasIrEmitter) "Infravermelho TV ${selectedBrand.displayName} Ativo" else "Volume e TV via HDMI-CEC",
                    color = if (hasIrEmitter) FireTvCyan else TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }

        // Confirmation banner if needed
        if (state.stage == Stage.READY) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                color = Color(0xFF1E1E1E),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("A TV respondeu aos comandos?", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Button(
                        onClick = confirm,
                        colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Sim", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------
// Segmented 4-Quadrant D-Pad Wheel (Fluid Tactile & Illuminated)
// -------------------------------------------------------------
@Composable
private fun SegmentedFireTvDPad(
    send: (TestKey) -> Unit,
    triggerHaptic: () -> Unit
) {
    val dpadSize = 264.dp
    val quadrantColor = DPadQuadrant
    val centerColor = DPadCenter
    var activeDirection by remember { mutableStateOf<TestKey?>(null) }

    Box(
        modifier = Modifier
            .size(dpadSize)
            .clip(CircleShape)
            .background(quadrantColor)
            .border(2.dp, Color(0xFF2E2E2E), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f
                    val dx = down.position.x - centerX
                    val dy = down.position.y - centerY
                    val dist = kotlin.math.hypot(dx, dy)
                    val innerRadius = 46.dp.toPx()
                    val outerRadius = size.width / 2f

                    if (dist <= outerRadius) {
                        triggerHaptic()
                        val key = if (dist <= innerRadius) {
                            TestKey.SELECT
                        } else {
                            val angle = (Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0
                            when {
                                angle >= 315.0 || angle < 45.0 -> TestKey.RIGHT
                                angle in 45.0..<135.0 -> TestKey.DOWN
                                angle in 135.0..<225.0 -> TestKey.LEFT
                                else -> TestKey.UP
                            }
                        }
                        activeDirection = key
                        send(key)
                        waitForUpOrCancellation()
                        activeDirection = null
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Full Quadrant Glow & Separator Lines
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val innerR = 46.dp.toPx()
            val outerR = size.width / 2f
            val highlightColor = Color(0x3800D4D8)

            // Draw whole glowing sector for active direction
            when (activeDirection) {
                TestKey.UP -> {
                    drawArc(
                        color = highlightColor,
                        startAngle = 225f,
                        sweepAngle = 90f,
                        useCenter = true,
                        size = size
                    )
                }
                TestKey.RIGHT -> {
                    drawArc(
                        color = highlightColor,
                        startAngle = 315f,
                        sweepAngle = 90f,
                        useCenter = true,
                        size = size
                    )
                }
                TestKey.DOWN -> {
                    drawArc(
                        color = highlightColor,
                        startAngle = 45f,
                        sweepAngle = 90f,
                        useCenter = true,
                        size = size
                    )
                }
                TestKey.LEFT -> {
                    drawArc(
                        color = highlightColor,
                        startAngle = 135f,
                        sweepAngle = 90f,
                        useCenter = true,
                        size = size
                    )
                }
                else -> Unit
            }

            // Visual Quadrant Separators (Subtle diagonal lines at 45°, 135°, 225°, 315°)
            val angles = listOf(45f, 135f, 225f, 315f)
            for (ang in angles) {
                val rad = Math.toRadians(ang.toDouble())
                val start = Offset(
                    center.x + (innerR * kotlin.math.cos(rad)).toFloat(),
                    center.y + (innerR * kotlin.math.sin(rad)).toFloat()
                )
                val end = Offset(
                    center.x + (outerR * kotlin.math.cos(rad)).toFloat(),
                    center.y + (outerR * kotlin.math.sin(rad)).toFloat()
                )
                drawLine(
                    color = Color(0xFF1B1B1B),
                    start = start,
                    end = end,
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        // Top Chevron
        Icon(
            painter = painterResource(R.drawable.ic_chevron_up),
            contentDescription = "Cima",
            tint = if (activeDirection == TestKey.UP) FireTvCyan else TextWhite,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp)
                .size(34.dp)
        )

        // Bottom Chevron
        Icon(
            painter = painterResource(R.drawable.ic_chevron_down),
            contentDescription = "Baixo",
            tint = if (activeDirection == TestKey.DOWN) FireTvCyan else TextWhite,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
                .size(34.dp)
        )

        // Left Chevron
        Icon(
            painter = painterResource(R.drawable.ic_chevron_left),
            contentDescription = "Esquerda",
            tint = if (activeDirection == TestKey.LEFT) FireTvCyan else TextWhite,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 18.dp)
                .size(34.dp)
        )

        // Right Chevron
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = "Direita",
            tint = if (activeDirection == TestKey.RIGHT) FireTvCyan else TextWhite,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 18.dp)
                .size(34.dp)
        )

        // Center Select / OK Button
        Surface(
            shape = CircleShape,
            color = if (activeDirection == TestKey.SELECT) Color(0xFF1D353A) else centerColor,
            border = androidx.compose.foundation.BorderStroke(2.dp, if (activeDirection == TestKey.SELECT) FireTvCyan else Color(0xFF2C2C2C)),
            modifier = Modifier.size(92.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                // Subtle tactile indent dot
                Surface(
                    shape = CircleShape,
                    color = if (activeDirection == TestKey.SELECT) FireTvCyan else Color(0xFF484848),
                    modifier = Modifier.size(10.dp)
                ) {}
            }
        }
    }
}

// -------------------------------------------------------------
// Apps Drawer Screen (Dynamic + Search + Catalog)
// -------------------------------------------------------------
@Composable
private fun AppsGridScreen(
    apps: List<TvApp>,
    onLaunch: (TvApp) -> Unit,
    onRefresh: () -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filteredApps = remember(apps, searchQuery) {
        if (searchQuery.isBlank()) apps
        else apps.filter { it.name.contains(searchQuery, ignoreCase = true) || it.appId.contains(searchQuery, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "APPS",
                    color = TextWhite,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${filteredApps.size} apps disponíveis na TV",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_remote),
                    contentDescription = "Atualizar apps da TV",
                    tint = FireTvCyan,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Buscar aplicativo...", color = TextMuted) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF1A1A1A),
                unfocusedContainerColor = Color(0xFF181818),
                focusedBorderColor = FireTvCyan,
                unfocusedBorderColor = Color(0xFF2C2C2C),
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite
            ),
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Text("✕", color = TextMuted, fontWeight = FontWeight.Bold)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )

        if (filteredApps.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (searchQuery.isNotEmpty()) "Nenhum app encontrado para \"$searchQuery\"" else "Nenhum app detectado na TV",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = onRefresh,
                        colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan)
                    ) {
                        Text("Detectar apps instalados", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().padding(top = 8.dp)
            ) {
                items(filteredApps, key = { it.appId }) { app ->
                    Surface(
                        onClick = { onLaunch(app) },
                        shape = RoundedCornerShape(12.dp),
                        color = Color(app.backgroundColorHex),
                        contentColor = Color(app.textColorHex),
                        modifier = Modifier.height(76.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                            Text(
                                text = app.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------
// Device Setup & Pairing Screen
// -------------------------------------------------------------
@Composable
private fun DeviceSetupScreen(
    state: RemoteState,
    search: () -> Unit,
    select: (FireDevice) -> Unit,
    verify: (String) -> Unit,
    forget: () -> Unit,
    isPaired: Boolean,
    onBackToRemote: () -> Unit,
    onConnectDirect: (String) -> Unit
) {
    var pin by rememberSaveable(state.selected?.id, state.stage == Stage.PIN) { mutableStateOf("") }
    var showManualIp by remember { mutableStateOf(false) }
    var manualIpText by remember { mutableStateOf("192.168.0.102") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CONTROLE UNIVERSAL", color = FireTvCyan, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (isPaired) {
                TextButton(onClick = onBackToRemote) {
                    Text("Voltar ao Controle", color = FireTvCyan)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Conectar Aparelhos", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = TextWhite)
            Text("Encontre e selecione sua Smart TV (TCL / Wi-Fi).", color = TextMuted)
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stageLabel(state.stage), color = FireTvCyan, fontWeight = FontWeight.SemiBold)
                    if (state.busy) {
                        TextButton(
                            onClick = forget,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Cancelar", color = Color(0xFFFF5252), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = FireTvCyan)
                Text(state.message, color = TextWhite)
            }
        }

        if (state.stage !in setOf(Stage.PIN, Stage.REJECTED)) {
            Button(
                onClick = search,
                enabled = !state.busy,
                colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Text(if (state.devices.isEmpty()) "Buscar Aparelhos" else "Buscar Novamente", color = Color.Black, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onBackToRemote,
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333333)),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.ic_tab_remote), contentDescription = null, tint = FireTvCyan, modifier = Modifier.size(18.dp))
                    Text("Usar Controle Remoto Universal (IR)", color = TextWhite)
                }
            }

            if (!showManualIp) {
                TextButton(
                    onClick = { showManualIp = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Conectar por IP manualmente", color = FireTvCyan, fontSize = 13.sp)
                }
            } else {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C2C2C)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Endereço IP da TV", color = TextWhite, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = manualIpText,
                                onValueChange = { manualIpText = it },
                                placeholder = { Text("Ex: 192.168.7.4", color = TextMuted) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = TextWhite,
                                    unfocusedTextColor = TextWhite,
                                    focusedBorderColor = FireTvCyan
                                )
                            )
                            Button(
                                onClick = {
                                    if (manualIpText.isNotBlank()) {
                                        onConnectDirect(manualIpText.trim())
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan)
                            ) {
                                Text("Conectar", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        state.devices.forEach { device ->
            OutlinedCard(
                onClick = { select(device) },
                enabled = !state.busy,
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.outlinedCardColors(containerColor = SurfaceCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C2C2C)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(device.name, fontWeight = FontWeight.Bold, color = TextWhite, style = MaterialTheme.typography.titleMedium)
                    Text("${device.modelLabel} • ${device.host}", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (state.selected?.id == device.id) "✓ TV Selecionada • Toque para Abrir o Controle" else "Toque para Conectar e Abrir o Controle",
                        color = FireTvCyan,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        if (state.stage in setOf(Stage.PIN, Stage.REJECTED)) {
            OutlinedTextField(
                value = pin,
                onValueChange = { value ->
                    val clean = value.filter { it in '0'..'9' }.take(4)
                    pin = clean
                    if (clean.length == 4 && !state.busy) {
                        verify(clean)
                    }
                },
                label = { Text("PIN de 4 números da TV", color = TextMuted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                enabled = !state.busy,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextWhite,
                    unfocusedTextColor = TextWhite,
                    focusedBorderColor = FireTvCyan,
                    unfocusedBorderColor = Color(0xFF333333),
                    cursorColor = FireTvCyan
                ),
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 8.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { verify(pin) },
                enabled = pin.length == 4 && !state.busy,
                colors = ButtonDefaults.buttonColors(containerColor = FireTvCyan),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) {
                if (state.busy) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.Black, strokeWidth = 2.dp)
                } else {
                    Text("Confirmar PIN", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (state.selected != null) {
            TextButton(onClick = forget, enabled = !state.busy) {
                Text("Esquecer pareamento deste aparelho", color = Color(0xFFEF4444))
            }
        }
    }
}

// -------------------------------------------------------------
// Small Helper Components
// -------------------------------------------------------------
@Composable
private fun ActionRoundButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(46.dp)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = TextWhite,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun CircleRemoteKey(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color(0xFF262626),
        contentColor = TextWhite,
        modifier = Modifier.size(64.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = TextWhite,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun TabItem(
    iconRes: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = if (selected) FireTvCyan else TextMuted,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) FireTvCyan else TextMuted
        )
    }
}

private fun stageLabel(stage: Stage): String = when (stage) {
    Stage.IDLE -> "Pronto para buscar"
    Stage.SEARCHING -> "Buscando aparelhos na rede..."
    Stage.EMPTY -> "Nenhum aparelho encontrado"
    Stage.DEVICES -> "Aparelhos encontrados"
    Stage.CONNECTING -> "Preparando pareamento..."
    Stage.PIN -> "Confira o código na TV"
    Stage.READY -> "Controle ativo"
    Stage.CONFIRMED -> "Funcionamento confirmado"
    Stage.REJECTED -> "Pareamento recusado"
    Stage.DISCONNECTED -> "Conexão indisponível"
    Stage.UNSUPPORTED -> "Método incompatível"
    Stage.ERROR -> "Não foi possível continuar"
}
