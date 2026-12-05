package com.retrohome.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

private val PowerRed = Color(0xFFE5484D)

/** Card used by the power dialogs (same look as the rename dialog). */
@Composable
private fun PowerCard(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FullScreenDialogWindow()
        Column(
            Modifier
                .widthIn(max = 430.dp)
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF151923))
                .border(1.dp, Palette.Border, RoundedCornerShape(24.dp))
                .padding(20.dp),
        ) { content() }
    }
}

/** Held power button: Sleep, Restart or Power off (Sleep is selected first — the gentlest). */
@Composable
fun PowerSheet(onSleep: () -> Unit, onRestart: () -> Unit, onPowerOff: () -> Unit, onDismiss: () -> Unit) {
    PowerCard(onDismiss) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { repeat(4) { delay(90); runCatching { first.requestFocus() } } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(PowerRed.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                AppIcon(Ic.Power, size = 18.dp, tint = PowerRed)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Power", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                Text("Retroid Pocket", color = Palette.TextDim, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PowerOption(Ic.Moon, "Sleep", Color(0xFF8AB4FF), Modifier.weight(1f).focusRequester(first), onSleep)
            PowerOption(Ic.Restart, "Restart", Palette.Accent, Modifier.weight(1f), onRestart)
            PowerOption(Ic.Power, "Power off", PowerRed, Modifier.weight(1f), onPowerOff)
        }
        Spacer(Modifier.height(14.dp))
        Row {
            Spacer(Modifier.weight(1f))
            PillButton("Cancel", onClick = onDismiss)
        }
    }
}

@Composable
private fun PowerOption(icon: Ic, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .tvClickable(RoundedCornerShape(18.dp), 1.04f, onClick = onClick)
            .background(Color.White.copy(alpha = 0.06f))
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(tint.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            AppIcon(icon, size = 22.dp, tint = tint)
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** First use of the power button: how to switch on "R6DECK Power" (a one-time step). */
@Composable
fun PowerSetupDialog(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    PowerCard(onDismiss) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { repeat(4) { delay(90); runCatching { first.requestFocus() } } }
        Text("Turn on R6DECK Power", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(10.dp))
        Text(
            "Android only lets an accessibility service put the device to sleep, power off / restart it through " +
                "the system power menu, or switch the RP6's Controller style. Switch on “R6DECK Power” once, and " +
                "the power button and the Controller page do it for you.",
            color = Palette.TextDim, fontSize = 12.5.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Settings → Accessibility → R6DECK Power → On",
            color = Palette.Text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "If it's greyed out: App info → R6DECK → ⋮ → Allow restricted settings, then try again.",
            color = Palette.TextDim, fontSize = 11.sp, lineHeight = 15.sp,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            PillButton("Cancel", onClick = onDismiss)
            PillButton("Open Accessibility", primary = true, icon = Ic.Settings, modifier = Modifier.focusRequester(first), onClick = onOpenSettings)
        }
    }
}
