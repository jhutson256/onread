package com.example.onread.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.onread.data.entity.ContactSettingEntity
import com.example.onread.ui.components.InfoButton
import com.example.onread.data.entity.GroupEntity
import com.example.onread.ui.components.DaysOfWeekSelector
import com.example.onread.ui.viewmodel.GroupsViewModel
import java.util.Locale
import kotlin.math.roundToInt
import java.util.UUID
import android.app.TimePickerDialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale

@Composable
fun GroupsScreen(
    viewModel: GroupsViewModel = viewModel()
) {
    val groups by viewModel.groups.collectAsState()
    val contacts by viewModel.contacts.collectAsState()
    val defaultDelayMinutes by viewModel.defaultDelayMinutes.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedGroupForEdit by remember { mutableStateOf<GroupEntity?>(null) }
    var selectedGroupForMembers by remember { mutableStateOf<GroupEntity?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Start a group")
            }
        }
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
                    text = "Your groups",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                InfoButton(
                    title = "Groups",
                    description = "Everyone in a group shares the same reminder settings. " +
                            "A group's settings replace the person's own settings."
                )
            }

            if (groups.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "No groups yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = { showCreateDialog = true }) {
                            Text("Start a group")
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
                    items(groups, key = { it.id }) { group ->
                        val memberCount = contacts.count { it.groupId == group.id }
                        GroupItemCard(
                            group = group,
                            memberCount = memberCount,
                            defaultDelayMinutes = defaultDelayMinutes,
                            onClick = { selectedGroupForEdit = group },
                            onManageMembers = { selectedGroupForMembers = group },
                            onDelete = { viewModel.deleteGroup(group) }
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        GroupEditDialog(
            group = null,
            defaultDelayMinutes = defaultDelayMinutes,
            onDismiss = { showCreateDialog = false },
            onSave = { newGroup ->
                viewModel.insertOrUpdateGroup(newGroup)
                showCreateDialog = false
            }
        )
    }

    selectedGroupForEdit?.let { group ->
        GroupEditDialog(
            group = group,
            defaultDelayMinutes = defaultDelayMinutes,
            onDismiss = { selectedGroupForEdit = null },
            onSave = { updated ->
                viewModel.insertOrUpdateGroup(updated)
                selectedGroupForEdit = null
            }
        )
    }

    selectedGroupForMembers?.let { group ->
        GroupMembersDialog(
            group = group,
            contacts = contacts,
            onDismiss = { selectedGroupForMembers = null },
            onToggleContact = { contactId: String, inGroup: Boolean ->
                viewModel.assignContactToGroup(contactId, if (inGroup) group.id else null)
            }
        )
    }
}

@Composable
fun GroupItemCard(
    group: GroupEntity,
    memberCount: Int,
    defaultDelayMinutes: Int,
    onClick: () -> Unit,
    onManageMembers: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (memberCount == 1) "1 person" else "$memberCount people",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                val scheduleText = if (group.useSpecificTime) {
                    val formattedTime = String.format(LocalLocale.current.platformLocale, "%02d:%02d", group.specificHour, group.specificMinute)
                    "Reminds you at $formattedTime"
                } else {
                    val delay = group.customDelayMinutes ?: defaultDelayMinutes
                    val delayFormatted = when {
                        delay < 60 -> "$delay minutes"
                        delay % 60 == 0 -> "${delay / 60} hours"
                        else -> "${delay / 60} hr ${delay % 60} min"
                    }
                    val delayType = if (group.customDelayMinutes != null) "group timing" else "your default"
                    "Reminds you after $delayFormatted ($delayType)"
                }
                Text(
                    text = scheduleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onManageMembers, modifier = Modifier.padding(end = 8.dp)) {
                    Text("Who's in it")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete group", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupEditDialog(
    group: GroupEntity?,
    defaultDelayMinutes: Int,
    onDismiss: () -> Unit,
    onSave: (GroupEntity) -> Unit
) {
    var name by remember {
        mutableStateOf(group?.name ?: "")
    }

    var isEnabled by remember {
        mutableStateOf(group?.isReminderEnabled ?: true)
    }

    var useSpecificTime by remember {
        mutableStateOf(group?.useSpecificTime ?: false)
    }

    var specificHour by remember {
        mutableIntStateOf(group?.specificHour ?: 9)
    }

    var specificMinute by remember {
        mutableIntStateOf(group?.specificMinute ?: 0)
    }

    var useTimeframe by remember {
        mutableStateOf(group?.useTimeframe ?: false)
    }

    var timeframeStartHour by remember {
        mutableIntStateOf(group?.timeframeStartHour ?: 9)
    }

    var timeframeStartMinute by remember {
        mutableIntStateOf(group?.timeframeStartMinute ?: 0)
    }

    var timeframeEndHour by remember {
        mutableIntStateOf(group?.timeframeEndHour ?: 21)
    }

    var timeframeEndMinute by remember {
        mutableIntStateOf(group?.timeframeEndMinute ?: 0)
    }

    var activeDaysOfWeek by remember {
        mutableStateOf(group?.activeDaysOfWeek ?: "MON,TUE,WED,THU,FRI,SAT,SUN")
    }

    var useCustomDelay by remember {
        mutableStateOf(group?.customDelayMinutes != null)
    }

    var delayMinutes by remember {
        mutableFloatStateOf(
            (group?.customDelayMinutes ?: defaultDelayMinutes).toFloat()
        )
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (group == null) "Start a group"
                else "Edit group"
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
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
                                delayMinutes.toInt() < 60 ->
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
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val groupId =
                            group?.id ?: UUID.randomUUID().toString()

                        onSave(
                            GroupEntity(
                                id = groupId,
                                name = name.trim(),
                                isReminderEnabled = isEnabled,
                                customDelayMinutes =
                                    if (!useSpecificTime && useCustomDelay) {
                                        delayMinutes.toInt()
                                    } else {
                                        null
                                    },
                                useSpecificTime = useSpecificTime,
                                specificHour = specificHour,
                                specificMinute = specificMinute,
                                useTimeframe = useTimeframe,
                                timeframeStartHour = timeframeStartHour,
                                timeframeStartMinute = timeframeStartMinute,
                                timeframeEndHour = timeframeEndHour,
                                timeframeEndMinute = timeframeEndMinute,
                                activeDaysOfWeek = activeDaysOfWeek
                            )
                        )
                    }
                },
                enabled = name.isNotBlank()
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
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showTimePicker = false
                    }
                ) {
                    Text("Cancel")
                }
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

@Composable
fun GroupMembersDialog(
    group: GroupEntity,
    contacts: List<ContactSettingEntity>,
    onDismiss: () -> Unit,
    onToggleContact: (String, Boolean) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val normalizedSearchQuery = searchQuery.trim()
    val filteredContacts = remember(contacts, normalizedSearchQuery) {
        if (normalizedSearchQuery.isEmpty()) {
            contacts
        } else {
            contacts.filter { contact ->
                contact.displayName.contains(normalizedSearchQuery, ignoreCase = true) ||
                        contact.phoneNumber.contains(normalizedSearchQuery, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Who's in ${group.name}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 400.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    placeholder = { Text("Search by name or phone") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                if (filteredContacts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (contacts.isEmpty()) "No contacts available" else "No contacts found.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredContacts, key = { it.contactId }) { contact ->
                            val isInGroup = contact.groupId == group.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleContact(contact.contactId, !isInGroup) }
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = contact.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Text(text = contact.phoneNumber, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Checkbox(
                                    checked = isInGroup,
                                    onCheckedChange = { checked -> onToggleContact(contact.contactId, checked) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}