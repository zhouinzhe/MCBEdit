package com.bedrockeditor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class CautionSeverity {
    HIGH,
    MEDIUM,
    INFO,
}

/**
 * Reusable Material 3 safety notice banner for high-risk save modifications.
 */
@Composable
fun DangerWarningBanner(
    title: String,
    message: String,
    severity: CautionSeverity = CautionSeverity.MEDIUM,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (severity) {
        CautionSeverity.HIGH -> MaterialTheme.colorScheme.errorContainer
        CautionSeverity.MEDIUM -> Color(0xFF78350F).copy(alpha = 0.22f)
        CautionSeverity.INFO -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
    }
    val contentColor = when (severity) {
        CautionSeverity.HIGH -> MaterialTheme.colorScheme.onErrorContainer
        CautionSeverity.MEDIUM -> Color(0xFFF59E0B)
        CautionSeverity.INFO -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val bodyColor = when (severity) {
        CautionSeverity.HIGH -> MaterialTheme.colorScheme.onErrorContainer
        CautionSeverity.MEDIUM -> MaterialTheme.colorScheme.onSurface
        CautionSeverity.INFO -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = if (severity == CautionSeverity.INFO) Icons.Default.Info else Icons.Default.Warning,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = bodyColor,
                )
            }
        }
    }
}
