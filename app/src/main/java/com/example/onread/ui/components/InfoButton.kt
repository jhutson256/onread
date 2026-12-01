package com.example.onread.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * A small ⓘ button that explains what a setting or section does.
 *
 * Put it right after a section title:
 *
 *     Row(verticalAlignment = Alignment.CenterVertically) {
 *         Text("When to remind me")
 *         InfoButton(
 *             title = "When to remind me",
 *             description = "How long Onread waits..."
 *         )
 *     }
 *
 * Tapping it opens a short popup with a "Got it" button.
 * Screen readers announce it as "About <title>".
 */
@Composable
fun InfoButton(
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    var showInfo by remember { mutableStateOf(false) }

    IconButton(
        onClick = { showInfo = true },
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = "About $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(title) },
            text = { Text(description) },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) {
                    Text("Got it")
                }
            }
        )
    }
}