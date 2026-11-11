package com.farm1.fanalarm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Big page title so it is always obvious which tab you are on. */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = FarmColors.TextSoft) }
        }
        trailing?.invoke()
    }
}

/** White rounded panel with a thin border — the one container style used everywhere. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = FarmColors.Surface,
        border = BorderStroke(1.dp, FarmColors.Line),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            title?.let {
                Text(it, style = MaterialTheme.typography.titleMedium)
                Box(Modifier.padding(bottom = 6.dp))
            }
            content()
        }
    }
}

enum class Tone { NORMAL, GOOD, BAD, WARN }

private fun Tone.color(): Color = when (this) {
    Tone.NORMAL -> FarmColors.Text
    Tone.GOOD -> FarmColors.Ok
    Tone.BAD -> FarmColors.Fault
    Tone.WARN -> FarmColors.Warn
}

/** "label ........ value" row with a coloured dot, wraps nicely when the system font is huge. */
@Composable
fun InfoRow(label: String, value: String, tone: Tone = Tone.NORMAL, divider: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(12.dp).background(
                if (tone == Tone.NORMAL) FarmColors.Line else tone.color(), CircleShape,
            )
        )
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = tone.color(),
            textAlign = TextAlign.End,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
    if (divider) HorizontalDivider(color = FarmColors.Line)
}

@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color? = null) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = if (color != null) ButtonDefaults.buttonColors(containerColor = color) else ButtonDefaults.buttonColors(),
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun BigOutlinedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

/** Coloured strip for "something needs your attention", with one action. */
@Composable
fun AttentionBar(text: String, actionText: String, onAction: () -> Unit, color: Color = FarmColors.Warn) {
    Surface(shape = MaterialTheme.shapes.large, color = color, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = color),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(actionText, style = MaterialTheme.typography.labelLarge) }
        }
    }
}
