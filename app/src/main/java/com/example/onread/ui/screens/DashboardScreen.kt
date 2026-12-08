package com.example.onread.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.onread.data.entity.ReminderEntity
import com.example.onread.ui.viewmodel.DashboardViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = viewModel()
) {
    val reminders by viewModel.reminders.collectAsState()
    var selectedFilter by remember { mutableStateOf("PENDING") }
    val filteredReminders = remember(reminders, selectedFilter) {
        reminders.filter {
            when (selectedFilter) {
                "PENDING" -> it.status == "PENDING"
                "HANDLED" -> it.status == "HANDLED" || it.status == "SENT" || it.status == "DISMISSED"
                else -> true
            }
        }.sortedByDescending { it.timestamp }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 8.dp)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Waiting on you",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            // Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFilter == "PENDING",
                    onClick = { selectedFilter = "PENDING" },
                    label = { Text("Waiting") },
                    leadingIcon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) }
                )
                FilterChip(
                    selected = selectedFilter == "HANDLED",
                    onClick = { selectedFilter = "HANDLED" },
                    label = { Text("Done") },
                    leadingIcon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null) }
                )
                FilterChip(
                    selected = selectedFilter == "ALL",
                    onClick = { selectedFilter = "ALL" },
                    label = { Text("All") }
                )
            }

            if (filteredReminders.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "You're all caught up!",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredReminders, key = { it.id }) { reminder ->
                        ReminderCard(
                            reminder = reminder,
                            onDismiss = { viewModel.dismissReminder(reminder.id) },
                            onMarkHandled = { viewModel.markReminderHandled(reminder) },
                            onDelete = { viewModel.deleteReminder(reminder) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ReminderCard(
    reminder: ReminderEntity,
    onDismiss: () -> Unit,
    onMarkHandled: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()) }
    val timeFormatted = dateFormat.format(Date(reminder.timestamp))

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val intent = if (reminder.threadId > 0L) {
                    Intent(Intent.ACTION_VIEW, Uri.parse("content://mms-sms/conversations/${reminder.threadId}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        Telephony.Sms.getDefaultSmsPackage(context)?.let { setPackage(it) }
                    }
                } else {
                    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${reminder.phoneNumber}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                try {
                    context.startActivity(intent)
                } catch (e: Exception) {
                    // Some messaging apps do not resolve the conversation URI
                    // when it is package-qualified. Retry without a package
                    // before falling back to a one-to-one SMS intent.
                    if (reminder.threadId > 0L && intent.`package` != null) {
                        try {
                            intent.setPackage(null)
                            context.startActivity(intent)
                            return@clickable
                        } catch (_: Exception) {
                        }
                    }
                    if (reminder.phoneNumber.isNotBlank()) {
                        val fallbackIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${reminder.phoneNumber}")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(fallbackIntent)
                        } catch (ex: Exception) {
                            ex.printStackTrace()
                        }
                    }
                }
            },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = reminder.contactName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = when (reminder.status) {
                        "PENDING" -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = when (reminder.status) {
                            "PENDING" -> "Waiting"
                            "SENT" -> "Reminded"
                            "HANDLED", "DISMISSED" -> "Done"
                            else -> reminder.status.lowercase().replaceFirstChar { it.uppercase() }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        color = when (reminder.status) {
                            "PENDING" -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Text(
                text = if (reminder.phoneNumber.isBlank() && reminder.threadId > 0L) {
                    "Group conversation"
                } else {
                    reminder.phoneNumber
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = reminder.messageBody,
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Texted you on $timeFormatted",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete reminder", tint = MaterialTheme.colorScheme.error)
                }
                if (reminder.status == "PENDING") {
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onDismiss) {
                        Text("Skip")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = onMarkHandled) {
                        Text("I replied")
                    }
                }
            }
        }
    }
}
