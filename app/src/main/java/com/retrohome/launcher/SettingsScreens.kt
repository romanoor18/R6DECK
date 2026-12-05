package com.retrohome.launcher

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

// ---------- Komponen kecil yang dipakai bersama ----------

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, icon: Ic? = null, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(40.dp)
                .tvClickable(CircleShape, 1.1f, onClick = onBack)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) { AppIcon(Ic.Back, size = 19.dp) }
        Spacer(Modifier.width(14.dp))
        if (icon != null) {
            AppIcon(icon, size = 24.dp, tint = Palette.TextDim)
            Spacer(Modifier.width(10.dp))
        }
        Column {
            Text(title, color = Palette.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
            subtitle?.let { Text(it, color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
fun PillButton(text: String, primary: Boolean = false, icon: Ic? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .tvClickable(PillShape, onClick = onClick)
            .background(if (primary) Color.White else Color.White.copy(alpha = 0.09f))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AppIcon(icon, tint = if (primary) Color.Black else Palette.Text, size = 15.dp)
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = if (primary) Color.Black else Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, dim: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        color = when { selected -> Color.Black; dim -> Palette.TextFaint; else -> Palette.Text },
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .tvClickable(PillShape, onClick = onClick)
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.07f))
            .padding(horizontal = 13.dp, vertical = 7.dp),
    )
}

/** A setting with a switch: the whole row is the button (clear focus outline), A / tap toggles it. */
@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .tvClickable(CardShape, 1.015f) { onChange(!checked) }
            .glass()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Palette.TextDim, fontSize = 11.sp)
        }
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green),
        )
    }
}

@Composable
private fun Section(title: String, icon: Ic) {
    Row(Modifier.padding(top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon, size = 16.dp, tint = Palette.TextDim)
        Spacer(Modifier.width(8.dp))
        Text(title.uppercase(), color = Palette.TextDim, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color.White, unfocusedBorderColor = Palette.Border,
    focusedLabelColor = Color.White, unfocusedLabelColor = Palette.TextDim,
    focusedTextColor = Palette.Text, unfocusedTextColor = Palette.Text, cursorColor = Palette.Accent,
)

// ---------- Profil (foto dari galeri + nama) ----------

@Composable
fun ProfileDialog(
    profile: UserProfile,
    onPickPhoto: () -> Unit,
    onSave: (String) -> Unit,
    onRemovePhoto: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(profile.name) { mutableStateOf(profile.name) }
    // Our own width: the platform default is narrower and would squeeze the buttons
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        FullScreenDialogWindow()
        Column(
            Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xFF13161E))
                .border(1.dp, Palette.Border, RoundedCornerShape(26.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Box(Modifier.tvClickable(CircleShape, 1.06f, onClick = onPickPhoto)) { Avatar(profile, 96) }
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(Color.White),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(Ic.Image, tint = Color.Black, size = 16.dp) }
            }
            Spacer(Modifier.height(16.dp))
            NativeTextField(
                value = name, onValueChange = { name = it }, label = "Name",
                kind = FieldKind.NAME, maxLength = 24, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Choose Photo", icon = Ic.Image, onClick = onPickPhoto)
                if (profile.photo != null) PillButton("Remove Photo", icon = Ic.Close, onClick = onRemovePhoto)
                PillButton("Save", primary = true, icon = Ic.Check) { onSave(name.ifBlank { "Player 1" }) }
            }
        }
    }
}

// ---------- Pengaturan ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    systems: List<SystemConfig>,
    profile: UserProfile,
    onEditProfile: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (SystemConfig) -> Unit,
    onDelete: (SystemConfig) -> Unit,
    onChangeEmulator: (SystemConfig, String, String?) -> Unit,
    onDetect: () -> Unit,
    onDeepScan: () -> Unit,
    sgdbKey: String,
    sgdbAuto: Boolean,
    artStatus: String?,
    onSaveKey: (String) -> Unit,
    onAutoChange: (Boolean) -> Unit,
    batteryPercent: Boolean,
    onBatteryPercent: (Boolean) -> Unit,
    onFetchAll: () -> Unit,
    /** Switch the RP6's Controller style (0 XBox, 1 Retro); calls back when done. */
    onSetStyle: (Int, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
    perfHelper: Boolean,
    onChangeMode: () -> Unit,
    soundOn: Boolean,
    onSound: (Boolean) -> Unit,
    onBack: () -> Unit,
    /** Name of the menu sound pack in use (null = R6DECK's own). */
    soundPack: String? = null,
    onAudio: () -> Unit = {},
    onRunSetup: () -> Unit = {},
    cleanRecents: Boolean = false,
    onCleanRecents: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    var confirmDelete by remember { mutableStateOf<SystemConfig?>(null) }
    var pickFor by remember { mutableStateOf<SystemConfig?>(null) }
    var appFor by remember { mutableStateOf<SystemConfig?>(null) }
    var keyInput by remember(sgdbKey) { mutableStateOf(sgdbKey) }
    var showKey by remember { mutableStateOf(false) }

    pickFor?.let { sys ->
        EmulatorPickerDialog(
            sys = sys,
            onPick = { e ->
                pickFor = null
                if (e.style == LaunchStyle.GENERIC) appFor = sys else onChangeEmulator(sys, e.id, null)
            },
            onDismiss = { pickFor = null },
        )
    }
    appFor?.let { sys ->
        AppPickerDialog(
            onPick = { a -> appFor = null; onChangeEmulator(sys, "generic", a.pkg) },
            onDismiss = { appFor = null },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF141722), Palette.Bg)))
            .padding(horizontal = 14.dp, vertical = 16.dp)
    ) {
        // Header: back · title · and a shortcut to the real Android settings
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ScreenHeader("Settings", "Systems, artwork, profile & launcher", Ic.Settings, onBack) }
            PillButton("Android Settings", icon = Ic.Settings) {
                ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides KeepClearOfEdges) {
        LazyColumn(
            Modifier.weight(1f).padding(top = 4.dp).fadeEdges(top = 0.08f, bottom = 0.12f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            // Side room: a selected button grows a little and must not touch the clipped edges
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 40.dp),
        ) {

            item { Section("Profile", Ic.Image) }
            item {
                Row(Modifier.fillMaxWidth().glass().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(profile, 46)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(profile.name, color = Palette.Text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        Text("Photo & name appear at the top right of the home screen", color = Palette.TextDim, fontSize = 11.sp)
                    }
                    PillButton("Edit Profile", icon = Ic.Image, onClick = onEditProfile)
                }
            }

            item { Section("Systems / Consoles", Ic.Gamepad) }
            items(systems, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().glass().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(systemColor(s), systemColor(s).copy(alpha = 0.6f)))),
                        contentAlignment = Alignment.Center,
                    ) { Text(shortName(s), color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = Palette.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(s.romPath, color = Palette.TextDim, fontSize = 10.5.sp, maxLines = 1)
                        Spacer(Modifier.height(6.dp))
                        // Tap to change this console's default emulator
                        Row(
                            Modifier
                                .tvClickable(PillShape) { pickFor = s }
                                .background(systemColor(s).copy(alpha = 0.22f))
                                .border(1.dp, systemColor(s).copy(alpha = 0.6f), PillShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(Ic.Play, size = 9.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Emulator: " + Emulators.displayName(ctx, s),
                                color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(4.dp))
                            AppIcon(Ic.ChevronDown, size = 12.dp)
                        }
                    }
                    PillButton("Edit") { onEdit(s) }
                    Spacer(Modifier.width(8.dp))
                    PillButton("Delete") { confirmDelete = s }
                }
            }
            item {
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Add System", primary = true, icon = Ic.Plus, onClick = onAdd)
                    PillButton("Detect Roms folders", icon = Ic.Sync, onClick = onDetect)
                    PillButton("Scan whole device", icon = Ic.Search, onClick = onDeepScan)
                }
            }

            item { Section("Artwork from SteamGridDB", Ic.Image) }
            item {
                Column(Modifier.fillMaxWidth().glass().padding(14.dp)) {
                    Text(
                        "Covers, wide Steam capsules, backgrounds & logos for your games and the apps on your home screen are fetched automatically from steamgriddb.com (when you're online). " +
                            "Needs a free API key: log in to SteamGridDB → Preferences → API, then paste it here.",
                        color = Palette.TextDim, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // The keyboard only opens when you choose to edit (A / tap), never just by
                        // moving the D-pad over the field; Done on the keyboard saves the key
                        // Hidden as dots (it's a password to your SteamGridDB account); Show to check it
                        NativeTextField(
                            value = keyInput, onValueChange = { keyInput = it },
                            label = "API key SteamGridDB", kind = FieldKind.PASSWORD,
                            onDone = { onSaveKey(it) },
                            revealed = showKey,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        PillButton(if (showKey) "Hide" else "Show") { showKey = !showKey }
                        Spacer(Modifier.width(8.dp))
                        PillButton("Save", primary = true) { onSaveKey(keyInput); showKey = false }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Switch + label are one button: clearly outlined when selected, A toggles
                        Row(
                            Modifier
                                .tvClickable(PillShape, 1.02f) { onAutoChange(!sgdbAuto) }
                                .padding(start = 2.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Switch(
                                checked = sgdbAuto, onCheckedChange = null,
                                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Automatic for new games", color = Palette.Text, fontSize = 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        PillButton("API key page") {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(SteamGridDb.KEY_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        PillButton(artStatus ?: "Fetch all artwork", icon = Ic.Sync, onClick = onFetchAll)
                    }
                }
            }

            item { Section("Performance Mode", Ic.Bolt) }
            item {
                Row(Modifier.fillMaxWidth().glass().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (perfHelper) "The mode button (top bar or side menu) switches Standard → Performance → High directly. " +
                            "The app colour follows the mode."
                        else "Install the R6DECK Perf Helper to switch modes directly. Without it, the mode button opens Quick Settings.",
                        color = Palette.TextDim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    PillButton(currentPerfMode?.short ?: "Mode", icon = Ic.Bolt, onClick = onChangeMode)
                }
            }

            item { Section("Controller", Ic.Gamepad) }
            item {
                // The RP6's real Controller style (what the buttons do), switched right here: R6DECK
                // presses the Quick Settings tile for you. The button hints follow it.
                val mode = rememberRetroidStyleMode()
                val shown = rememberPadStyle()
                var switchingTo by remember { mutableStateOf<Int?>(null) }
                Column(Modifier.fillMaxWidth().glass().padding(14.dp)) {
                    Text(
                        "The RP6's Controller style: what the buttons do (XBox: A at the bottom · Retro: A on the right). " +
                            "R6DECK switches it right here (through the R6DECK Perf Helper), and the button hints follow it.",
                        color = Palette.TextDim, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    // Wraps onto a second line on a narrow (portrait) screen instead of running off it
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0 to "XBox", 1 to "Retro").forEach { (m, label) ->
                            Chip(if (switchingTo == m) "$label…" else label, selected = (switchingTo ?: mode) == m) {
                                if (switchingTo != null || mode == m) return@Chip
                                Sfx.play(Sfx.S.TAB)
                                switchingTo = m
                                onSetStyle(m) { switchingTo = null }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        // Live preview: each button where it sits
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(32.dp)) {
                            listOf("A" to "OK", "B" to "Back", "X" to "", "Y" to "").forEach { (b, what) ->
                                BtnGlyph(b, shown)
                                Spacer(Modifier.width(4.dp))
                                Text(if (what.isEmpty()) b else "$b · $what", color = Palette.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(12.dp))
                            }
                        }
                    }
                }
            }

            item { Section("Launcher", Ic.Home) }
            item {
                SwitchRow("Battery percentage", "Always show the number on top of the battery ring", batteryPercent, onBatteryPercent)
            }
            item {
                SwitchRow("Sound effects", "Sounds when you move, select, open menus and launch games", soundOn, onSound)
            }
            item {
                SwitchRow(
                    "Clean also clears Recents",
                    "Clean always stops every background app silently. On: it also presses Clear all in Recents (needs R6DECK Power; Recents shows for a moment)",
                    cleanRecents, onCleanRecents,
                )
            }

            item { Section("Audio", Ic.Music) }
            item {
                // Like Audio Loader on the Steam Deck: menu sound packs from the community (DeckThemes)
                Row(Modifier.fillMaxWidth().glass().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Menu sounds", color = Palette.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "In use: ${soundPack ?: "R6DECK (built in)"} · download sound packs made for the Steam Deck (PS5, Switch, Persona…)",
                            color = Palette.TextDim, fontSize = 11.5.sp, lineHeight = 16.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    PillButton("Sound packs", primary = true, icon = Ic.Music, onClick = onAudio)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Set as default Home", icon = Ic.Home) {
                        ctx.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    PillButton("Run setup again", icon = Ic.Restart, onClick = onRunSetup)
                    PillButton("Android Settings", icon = Ic.Settings) {
                        ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            item {
                Text(
                    "Buttons: A play · B back · X favorite · Y sync · L1/R1 category · SELECT menu · START settings\n" +
                        "Local art: <ROM folder>/Imgs or covers/<ROM name>.png · fanart/<ROM name>.jpg · logos/<ROM name>.png",
                    color = Palette.TextFaint, fontSize = 10.5.sp, lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
                )
            }
        }
        }
    }

    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = Color(0xFF13161E),
            title = { Text("Delete ${s.name}?", color = Palette.Text) },
            text = { Text("Games from this system will be removed from the launcher. Your ROM files are not deleted.", color = Palette.TextDim) },
            confirmButton = { TextButton(onClick = { onDelete(s); confirmDelete = null }) { Text("Delete", color = Palette.Accent) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel", color = Palette.Text) } },
        )
    }
}

// ---------- Tambah / ubah sistem: pilih konsol, folder ROM & emulator ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SystemEditor(initial: SystemConfig?, onSave: (SystemConfig) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val initPreset = SystemPresets.byKey(initial?.presetKey ?: "psp")
    var presetKey by remember { mutableStateOf(initPreset.key) }
    var name by remember { mutableStateOf(initial?.name ?: initPreset.name) }
    var path by remember { mutableStateOf(initial?.romPath ?: defaultRomPath(ctx, initPreset)) }
    var exts by remember { mutableStateOf(initial?.extensions?.joinToString(", ") ?: initPreset.extensions.joinToString(", ")) }
    var emuId by remember { mutableStateOf(initial?.emulatorId ?: initPreset.emulators.first()) }
    var core by remember { mutableStateOf(initial?.retroarchCore ?: initPreset.core ?: "") }
    var pkg by remember { mutableStateOf(initial?.packageName) }
    var useContent by remember { mutableStateOf(initial?.useContentUri ?: Emulators.byId(emuId).preferContentUri) }
    var showAppPicker by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { Repository.treeUriToPath(it) }?.let { path = it }
    }

    LaunchedEffect(path, exts) {
        found = null
        found = withContext(Dispatchers.IO) { Repository.scanFolder(File(path), parseExts(exts)).size }
    }

    fun applyPreset(p: SystemPreset) {
        val oldDefault = defaultRomPath(ctx, SystemPresets.byKey(presetKey))
        presetKey = p.key
        name = p.name
        exts = p.extensions.joinToString(", ")
        emuId = p.emulators.first()
        core = p.core ?: ""
        pkg = null
        useContent = Emulators.byId(emuId).preferContentUri
        if (path.isBlank() || path == oldDefault) path = defaultRomPath(ctx, p)
    }

    val profile = Emulators.byId(emuId)
    val preset = SystemPresets.byKey(presetKey)

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF141722), Palette.Bg)))
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        ScreenHeader(if (initial == null) "Add System" else "Edit ${initial.name}", icon = Ic.Gamepad, onBack = onCancel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {

            Section("1 · Choose console", Ic.Gamepad)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SystemPresets.all.forEach { p -> Chip(p.name, p.key == presetKey) { applyPreset(p) } }
            }

            Section("2 · ROM folder", Ic.Library)
            Row(verticalAlignment = Alignment.CenterVertically) {
                NativeTextField(value = path, onValueChange = { path = it }, label = "Folder path", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                PillButton("Choose Folder", primary = true) { folderPicker.launch(null) }
            }
            Text(
                when (val f = found) {
                    null -> "Checking folder…"
                    0 -> if (File(path).isDirectory) "Folder exists, but no matching games yet" else "Folder not found"
                    else -> "✓ Found $f games"
                },
                color = if ((found ?: 0) > 0) Palette.Green else Palette.TextDim,
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 7.dp),
            )

            Section("3 · Choose emulator", Ic.Play)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val ordered = Emulators.all.sortedBy { e -> preset.emulators.indexOf(e.id).let { if (it < 0) 99 else it } }
                ordered.forEach { e ->
                    val installed = e.style == LaunchStyle.GENERIC || Emulators.installedPackage(ctx, e) != null
                    Chip(e.label + if (installed) "" else "  (not installed)", selected = e.id == emuId, dim = !installed) {
                        emuId = e.id
                        pkg = null
                        useContent = e.preferContentUri
                    }
                }
            }

            when (profile.style) {
                LaunchStyle.RETROARCH -> {
                    Spacer(Modifier.height(12.dp))
                    NativeTextField(value = core, onValueChange = { core = it.trim() }, label = "Core RetroArch", modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RETROARCH_CORES.forEach { c -> Chip(c, c == core) { core = c } }
                    }
                }
                LaunchStyle.GENERIC -> {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("App: " + (Emulators.appLabel(ctx, pkg) ?: "not chosen"), color = Palette.Text, modifier = Modifier.weight(1f))
                        PillButton("Choose App", primary = true) { showAppPicker = true }
                    }
                }
                else -> {}
            }
            if (profile.style == LaunchStyle.VIEW_FILE || profile.style == LaunchStyle.GENERIC) {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = useContent, onCheckedChange = { useContent = it }, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent))
                    Spacer(Modifier.width(10.dp))
                    Text("Send as content:// (turn on if the emulator can't open games)", color = Palette.TextDim, fontSize = 12.sp)
                }
            }

            Section("4 · More", Ic.Settings)
            NativeTextField(value = name, onValueChange = { name = it }, label = "Display name", kind = FieldKind.NAME, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            NativeTextField(value = exts, onValueChange = { exts = it }, label = "ROM file extensions (comma separated)", modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = Palette.Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)) }
            Spacer(Modifier.height(16.dp))
        }

        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Save & Sync", primary = true, icon = Ic.Check) {
                error = when {
                    path.isBlank() -> "ROM folder is empty"
                    parseExts(exts).isEmpty() -> "File extensions are empty"
                    profile.style == LaunchStyle.GENERIC && pkg == null -> "Choose the emulator app first"
                    profile.style == LaunchStyle.RETROARCH && core.isBlank() -> "Set the RetroArch core"
                    else -> null
                }
                if (error == null) onSave(
                    SystemConfig(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        presetKey = presetKey,
                        name = name.ifBlank { preset.name },
                        romPath = path.trimEnd('/'),
                        extensions = parseExts(exts),
                        emulatorId = emuId,
                        packageName = pkg,
                        retroarchCore = core.ifBlank { null },
                        useContentUri = useContent,
                    )
                )
            }
            PillButton("Cancel", onClick = onCancel)
        }
    }

    if (showAppPicker) AppPickerDialog(
        onPick = { pkg = it.pkg; showAppPicker = false },
        onDismiss = { showAppPicker = false },
    )
}

/** Choose the default emulator for one console. Installed ones are marked, recommended ones come first. */
@Composable
private fun EmulatorPickerDialog(sys: SystemConfig, onPick: (EmulatorProfile) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val preset = SystemPresets.byKey(sys.presetKey)
    val ordered = remember(sys.presetKey) {
        Emulators.all.sortedBy { e -> preset.emulators.indexOf(e.id).let { if (it < 0) 99 else it } }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF13161E),
        title = {
            Column {
                Text("Default emulator", color = Palette.Text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(sys.name, color = Palette.TextDim, fontSize = 12.sp)
            }
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(ordered, key = { it.id }) { e ->
                    val pkg = Emulators.installedPackage(ctx, e)
                    val installed = e.style == LaunchStyle.GENERIC || pkg != null
                    val selected = e.id == sys.emulatorId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tvClickable(SmallShape, 1.02f) { onPick(e) }
                            .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val icon = pkg?.let { rememberAppIcon(it) }
                            if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(32.dp))
                            else AppIcon(if (e.style == LaunchStyle.GENERIC) Ic.Apps else Ic.Gamepad, size = 18.dp, tint = Palette.TextDim)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.label, color = if (installed) Palette.Text else Palette.TextFaint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                when {
                                    e.style == LaunchStyle.GENERIC -> "Pick any installed app"
                                    installed && e.id in preset.emulators -> "Installed · Recommended"
                                    installed -> "Installed"
                                    e.id in preset.emulators -> "Not installed · Recommended"
                                    else -> "Not installed"
                                },
                                color = if (installed) Palette.Green else Palette.TextFaint, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (selected) AppIcon(Ic.Check, size = 18.dp, tint = Palette.Green)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Palette.Text) } },
    )
}

@Composable
private fun AppPickerDialog(onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { launchableApps(ctx) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF13161E),
        title = { Text("Choose emulator app", color = Palette.Text) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(apps, key = { it.pkg }) { a ->
                    Row(
                        Modifier.fillMaxWidth().tvClickable(SmallShape, 1.02f) { onPick(a) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = rememberAppIcon(a.pkg)
                        Box(Modifier.size(34.dp)) {
                            if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(34.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(a.label, color = Palette.Text, fontWeight = FontWeight.SemiBold)
                            Text(a.pkg, fontSize = 10.sp, color = Palette.TextFaint)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Palette.Text) } },
    )
}

private fun parseExts(s: String): List<String> =
    s.split(',', ' ', ';').map { it.trim().trimStart('.').lowercase() }.filter { it.isNotEmpty() }.distinct()

/** Pakai folder yang sudah ada di SD/Roms kalau ketemu (misal Roms/PSP), kalau tidak, saran default. */
private fun defaultRomPath(ctx: android.content.Context, p: SystemPreset): String =
    Repository.suggestPath(ctx, p) ?: "/storage/emulated/0/ROMs/${p.folder}"

/** Untuk tombol "Choose Photo": contract pemilih foto sistem. */
fun photoPickerRequest() = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
