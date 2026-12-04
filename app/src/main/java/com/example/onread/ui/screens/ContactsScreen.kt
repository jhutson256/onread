package com.example.onread.ui.screens

import android.Manifest
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContactPhone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.onread.data.entity.ContactSettingEntity
import com.example.onread.ui.components.InfoButton
import com.example.onread.data.entity.GroupEntity
import com.example.onread.ui.components.DaysOfWeekSelector
import com.example.onread.ui.viewmodel.ContactsViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalLocale

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun ContactsScreen(
    viewModel: ContactsViewModel = viewModel()
) {
    val contacts by viewModel.contactSettings.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val defaultDelayMinutes by viewModel.defaultDelayMinutes.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedContact by remember { mutableStateOf<ContactSettingEntity?>(null) }

    val contactsPermissionState =
        rememberPermissionState(Manifest.permission.READ_CONTACTS)

    val filteredContacts = contacts.filter {
        it.displayName.contains(searchQuery, ignoreCase = true) ||
                it.phoneNumber.contains(searchQuery, ignoreCase = true)
    }.sortedBy { it.displayName.lowercase() }

    val isSyncing by viewModel.isSyncing.collectAsState()

    val rotation = remember { Animatable(0f) }

    LaunchedEffect(isSyncing) {
        if (isSyncing) {
            rotation.snapTo(0f)
            rotation.animateTo(
                targetValue = -360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 1000,
                        easing = LinearEasing
                    ),
                    repeatMode = RepeatMode.Restart
                )
            )
        } else {
            rotation.snapTo(0f)
        }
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
                    .padding(top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Your people",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                IconButton(
                    onClick = {
                        if (contactsPermissionState.status.isGranted) {
                            viewModel.syncContacts()
                        } else {
                            contactsPermissionState.launchPermissionRequest()
                        }
                    },
                    enabled = !isSyncing
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "Refresh contacts",
                        modifier = Modifier.graphicsLayer {
                            rotationZ = rotation.value
                        }
                    )
                }
            }

            if (!contactsPermissionState.status.isGranted) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Let Onread see your contacts",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = "Onread needs access to your contacts so you can choose who to get reminders for.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Button(
                            onClick = {
                                contactsPermissionState.launchPermissionRequest()
                            }
                        ) {
                            Text("Allow access")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                placeholder = { Text("Find someone…") },
                leadingIcon = {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null
                    )
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium
            )

            if (contacts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContactPhone,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "No one here yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Button(
                            onClick = {
                                if (contactsPermissionState.status.isGranted) {
                                    viewModel.syncContacts()
                                } else {
                                    contactsPermissionState.launchPermissionRequest()
                                }
                            }
                        ) {
                            Text("Bring in my contacts")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        filteredContacts,
                        key = { it.contactId }
                    ) { contact ->
                        val group = groups.find {
                            it.id == contact.groupId
                        }

                        ContactItemCard(
                            contact = contact,
                            groupName = group?.name,
                            defaultDelayMinutes = defaultDelayMinutes,
                            onClick = {
                                selectedContact = contact
                            },
                            onToggleReminder = { enabled ->
                                viewModel.updateContactSetting(
                                    contact.copy(
                                        isReminderEnabled = enabled
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    selectedContact?.let { contact ->
        ContactSettingDialog(
            contact = contact,
            groups = groups,
            defaultDelayMinutes = defaultDelayMinutes,
            onDismiss = {
                selectedContact = null
            },
            onSave = { updated ->
                viewModel.updateContactSetting(updated)
                selectedContact = null
            }
        )
    }
}

@Composable
fun ContactItemCard(
    contact: ContactSettingEntity,
    groupName: String?,
    defaultDelayMinutes: Int,
    onClick: () -> Unit,
    onToggleReminder: (Boolean) -> Unit
) {
    val effectiveDelayMinutes =
        contact.customDelayMinutes ?: defaultDelayMinutes

    val delayType =
        if (contact.customDelayMinutes != null) "their own timing" else "your default"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 1.dp
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = contact.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = contact.phoneNumber,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!groupName.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = "Group: $groupName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                val scheduleText =
                    if (contact.useSpecificTime) {
                        "Reminds you at ${
                            String.format(
                                LocalLocale.current.platformLocale,
                                "%02d:%02d",
                                contact.specificHour,
                                contact.specificMinute
                            )
                        }"
                    } else {
                        val delayFormatted = when {
                            effectiveDelayMinutes < 60 ->
                                "$effectiveDelayMinutes minutes"

                            effectiveDelayMinutes % 60 == 0 ->
                                "${effectiveDelayMinutes / 60} hours"

                            else ->
                                "${effectiveDelayMinutes / 60} hr ${
                                    effectiveDelayMinutes % 60
                                } min"
                        }

                        "Reminds you after $delayFormatted ($delayType)"
                    }

                Text(
                    text = scheduleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Switch(
                checked = contact.isReminderEnabled,
                onCheckedChange = onToggleReminder
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactSettingDialog(
    contact: ContactSettingEntity,
    groups: List<GroupEntity>,
    defaultDelayMinutes: Int,
    onDismiss: () -> Unit,
    onSave: (ContactSettingEntity) -> Unit
) {
    var isEnabled by remember {
        mutableStateOf(contact.isReminderEnabled)
    }

    var selectedGroupId by remember {
        mutableStateOf(contact.groupId)
    }

    var useSpecificTime by remember {
        mutableStateOf(contact.useSpecificTime)
    }

    var specificHour by remember {
        mutableIntStateOf(contact.specificHour)
    }

    var specificMinute by remember {
        mutableIntStateOf(contact.specificMinute)
    }

    var useTimeframe by remember {
        mutableStateOf(contact.useTimeframe)
    }

    var timeframeStartHour by remember {
        mutableIntStateOf(contact.timeframeStartHour)
    }

    var timeframeStartMinute by remember {
        mutableIntStateOf(contact.timeframeStartMinute)
    }

    var timeframeEndHour by remember {
        mutableIntStateOf(contact.timeframeEndHour)
    }

    var timeframeEndMinute by remember {
        mutableIntStateOf(contact.timeframeEndMinute)
    }

    var activeDaysOfWeek by remember {
        mutableStateOf(contact.activeDaysOfWeek)
    }

    var useCustomDelay by remember {
        mutableStateOf(contact.customDelayMinutes != null)
    }

    var delayMinutes by remember {
        mutableFloatStateOf(
            (contact.customDelayMinutes ?: defaultDelayMinutes).toFloat()
        )
    }

    var expandedGroupDropdown by remember {
        mutableStateOf(false)
    }

    var showTimePicker by remember {
        mutableStateOf(false)
    }

    var showStartTimePicker by remember {
        mutableStateOf(false)
    }

    var showEndTimePicker by remember {
        mutableStateOf(false)
    }

    val effectiveMinutes =
        if (useCustomDelay) delayMinutes.toInt()
        else defaultDelayMinutes

    val delayType = when {
        useSpecificTime -> "At a set time each day"
        useCustomDelay -> "Their own timing"
        else -> "Your default timing"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Reminders for ${contact.displayName}")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = contact.phoneNumber,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Remind me to reply")

                    Switch(
                        checked = isEnabled,
                        onCheckedChange = {
                            isEnabled = it
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    "Group",
                    style = MaterialTheme.typography.labelMedium
                )

                Spacer(modifier = Modifier.height(4.dp))

                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            expandedGroupDropdown = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val groupName =
                            groups.find { it.id == selectedGroupId }?.name
                                ?: "No group"

                        Text("Group: $groupName")
                    }

                    DropdownMenu(
                        expanded = expandedGroupDropdown,
                        onDismissRequest = {
                            expandedGroupDropdown = false
                        }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text("No group")
                            },
                            onClick = {
                                selectedGroupId = null
                                expandedGroupDropdown = false
                            }
                        )

                        groups.forEach { group ->
                            DropdownMenuItem(
                                text = {
                                    Text(group.name)
                                },
                                onClick = {
                                    selectedGroupId = group.id
                                    expandedGroupDropdown = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Remind me at a set time")

                    Switch(
                        checked = useSpecificTime,
                        onCheckedChange = {
                            useSpecificTime = it
                        }
                    )
                }

                if (useSpecificTime) {
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Remind me at",
                                style = MaterialTheme.typography.bodyMedium
                            )

                            Spacer(modifier = Modifier.height(2.dp))

                            val displayHour =
                                if (specificHour == 0) 12
                                else if (specificHour > 12) specificHour - 12
                                else specificHour

                            val amPm =
                                if (specificHour >= 12) "PM" else "AM"

                            val formattedTime = String.format(
                                LocalLocale.current.platformLocale,
                                "%d:%02d %s",
                                displayHour,
                                specificMinute,
                                amPm
                            )

                            Text(
                                text = formattedTime,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Button(
                            onClick = {
                                showTimePicker = true
                            }
                        ) {
                            Text("Change Time")
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Remind me after")

                        Switch(
                            checked = useCustomDelay,
                            onCheckedChange = {
                                useCustomDelay = it
                            }
                        )
                    }

                    if (useCustomDelay) {
                        val delayOptions = remember {
                            buildList {
                                add(1)
                                add(5)
                                addAll((10..60 step 5).toList())
                                addAll((90..720 step 30).toList())
                                addAll((780..1440 step 60).toList())
                            }
                        }

                        val currentIndex =
                            delayOptions.indexOfFirst {
                                it >= delayMinutes.toInt()
                            }.coerceAtLeast(0)

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = when {
                                delayMinutes < 60 ->
                                    "Delay: ${delayMinutes.toInt()} minutes"

                                delayMinutes.toInt() % 60 == 0 ->
                                    "Delay: ${
                                        delayMinutes.toInt() / 60
                                    } hours"

                                else ->
                                    "Delay: ${
                                        delayMinutes.toInt() / 60
                                    } hr ${
                                        delayMinutes.toInt() % 60
                                    } min"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )

                        Slider(
                            value = currentIndex.toFloat(),
                            onValueChange = { value ->
                                delayMinutes =
                                    delayOptions[value.roundToInt()].toFloat()
                            },
                            valueRange =
                                0f..delayOptions.lastIndex.toFloat(),
                            steps = 0
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Use Custom Timeframe & Days")

                    Switch(
                        checked = useTimeframe,
                        onCheckedChange = {
                            useTimeframe = it
                        }
                    )
                }

                if (useTimeframe) {
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Start Time", style = MaterialTheme.typography.bodySmall)
                            val startDisplay = if (timeframeStartHour == 0) 12 else if (timeframeStartHour > 12) timeframeStartHour - 12 else timeframeStartHour
                            val startAmPm = if (timeframeStartHour >= 12) "PM" else "AM"
                            Text(
                                String.format(LocalLocale.current.platformLocale, "%d:%02d %s", startDisplay, timeframeStartMinute, startAmPm),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedButton(onClick = { showStartTimePicker = true }) {
                            Text("Start Time")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("End Time", style = MaterialTheme.typography.bodySmall)
                            val endDisplay = if (timeframeEndHour == 0) 12 else if (timeframeEndHour > 12) timeframeEndHour - 12 else timeframeEndHour
                            val endAmPm = if (timeframeEndHour >= 12) "PM" else "AM"
                            Text(
                                String.format(LocalLocale.current.platformLocale, "%d:%02d %s", endDisplay, timeframeEndMinute, endAmPm),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedButton(onClick = { showEndTimePicker = true }) {
                            Text("End Time")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text("Active Days", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(4.dp))
                DaysOfWeekSelector(
                    activeDaysStr = activeDaysOfWeek,
                    onActiveDaysChanged = { activeDaysOfWeek = it }
                )

                Spacer(modifier = Modifier.height(16.dp))

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor =
                            MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "What will happen",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            InfoButton(
                                title = "What will happen",
                                description = "This is when Onread will actually remind you about this person, " +
                                        "after combining their settings, their group, and your defaults."
                            )
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = delayType,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        if (!useSpecificTime) {
                            Text(
                                text = "Reminds you after ${
                                    when {
                                        effectiveMinutes < 60 ->
                                            "$effectiveMinutes minutes"

                                        effectiveMinutes % 60 == 0 ->
                                            "${effectiveMinutes / 60} hours"

                                        else ->
                                            "${effectiveMinutes / 60} hr ${
                                                effectiveMinutes % 60
                                            } min"
                                    }
                                }",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Text(
                                text = "Reminds you at ${
                                    String.format(
                                        LocalLocale.current.platformLocale,
                                        "%02d:%02d",
                                        specificHour,
                                        specificMinute
                                    )
                                }",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        contact.copy(
                            isReminderEnabled = isEnabled,
                            groupId = selectedGroupId,
                            useSpecificTime = useSpecificTime,
                            specificHour = specificHour,
                            specificMinute = specificMinute,
                            customDelayMinutes =
                                if (!useSpecificTime && useCustomDelay) {
                                    delayMinutes.toInt()
                                } else {
                                    null
                                },
                            useTimeframe = useTimeframe,
                            timeframeStartHour = timeframeStartHour,
                            timeframeStartMinute = timeframeStartMinute,
                            timeframeEndHour = timeframeEndHour,
                            timeframeEndMinute = timeframeEndMinute,
                            activeDaysOfWeek = activeDaysOfWeek
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text("Cancel")
            }
        }
    )

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = specificHour,
            initialMinute = specificMinute,
            is24Hour = false
        )

        TimePickerDialog(
            onDismissRequest = {
                showTimePicker = false
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        specificHour = timePickerState.hour
                        specificMinute = timePickerState.minute
                        showTimePicker = false
                    }
                ) {
                    Text("OK")
                }
            },
            title = {
                Text("Select Time")
            }
        ) {
            TimePicker(
                state = timePickerState,
                colors = TimePickerDefaults.colors(
                    selectorColor = MaterialTheme.colorScheme.primary,

                    periodSelectorSelectedContainerColor =
                        MaterialTheme.colorScheme.primary,

                    periodSelectorSelectedContentColor =
                        MaterialTheme.colorScheme.onPrimary,

                    timeSelectorSelectedContainerColor =
                        MaterialTheme.colorScheme.primary,

                    timeSelectorSelectedContentColor =
                        MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }

    if (showStartTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = timeframeStartHour,
            initialMinute = timeframeStartMinute,
            is24Hour = false
        )

        TimePickerDialog(
            onDismissRequest = { showStartTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        timeframeStartHour = timePickerState.hour
                        timeframeStartMinute = timePickerState.minute
                        showStartTimePicker = false
                    }
                ) { Text("OK") }
            },
            title = { Text("Select Start Time") }
        ) {
            TimePicker(
                state = timePickerState,
                colors = TimePickerDefaults.colors(
                    selectorColor = MaterialTheme.colorScheme.primary,
                    periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
                    periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
                    timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
                    timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }

    if (showEndTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = timeframeEndHour,
            initialMinute = timeframeEndMinute,
            is24Hour = false
        )

        TimePickerDialog(
            onDismissRequest = { showEndTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        timeframeEndHour = timePickerState.hour
                        timeframeEndMinute = timePickerState.minute
                        showEndTimePicker = false
                    }
                ) { Text("OK") }
            },
            title = { Text("Select End Time") }
        ) {
            TimePicker(
                state = timePickerState,
                colors = TimePickerDefaults.colors(
                    selectorColor = MaterialTheme.colorScheme.primary,
                    periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
                    periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
                    timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
                    timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }
}