package com.nickshulhin.osmomo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickshulhin.osmomo.BuildConfig

private val AboutAccent = Color(0xFFFF0000)
private val AboutSurface = Color(0xFF181818)
private val AboutPanel = Color(0xFF212121)
private val AboutBorder = Color(0xFF3F3F3F)
private val AboutPrimary = Color(0xFFFFFFFF)
private val AboutSecondary = Color(0xFFAAAAAA)

/** Small circular info button matching the black/red Osmomo chrome. */
@Composable
fun AboutIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(AboutPanel)
            .border(1.dp, AboutBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("i", color = AboutPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun OsmomoAboutDialog(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AboutSurface,
        titleContentColor = AboutPrimary,
        textContentColor = AboutSecondary,
        title = { Text("About Osmomo", fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Version", color = AboutSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            BuildConfig.VERSION_NAME,
                            color = AboutPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Author", color = AboutSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Text("Nick Shulhin", color = AboutPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Website", color = AboutSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    AboutLink("nickshulhin.com") {
                        runCatching { uriHandler.openUri("https://nickshulhin.com") }
                    }
                    AboutLink("github.com/nickshulhin/Osmomo") {
                        runCatching { uriHandler.openUri("https://github.com/nickshulhin/Osmomo") }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Based on open-source projects", color = AboutSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    AboutLink("Kaze for DJI") {
                        runCatching { uriHandler.openUri("https://github.com/brianmerchant/Kaze-for-DJI") }
                    }
                    AboutLink("Osmosis") {
                        runCatching { uriHandler.openUri("https://github.com/KonradIT/Osmosis") }
                    }
                    AboutLink("dji-remote") {
                        runCatching { uriHandler.openUri("https://github.com/dimadesu/dji-remote") }
                    }
                    AboutLink("OpenPocketCine protocol notes") {
                        runCatching { uriHandler.openUri("https://openpocketcine.app/docs/protocol/commands") }
                    }
                }
                Text(
                    "© 2026 Nick Shulhin",
                    color = AboutSecondary.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = AboutAccent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun AboutLink(
    label: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AboutPanel)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = AboutAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text("↗", color = AboutSecondary, fontSize = 12.sp)
    }
}
