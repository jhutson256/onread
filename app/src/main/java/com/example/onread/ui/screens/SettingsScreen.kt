package com.example.onread.ui.screens

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.onread.ui.components.DaysOfWeekSelector
import com.example.onread.ui.viewmodel.SettingsViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalLocale

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(
    ExperimentalPermissionsApi::class,
    ExperimentalMaterial3Api::class
)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = viewModel(),
    onReplayTutorial: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = remember { context.findActivity() }
    val alarmManager = remember {
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    }

    val colorTheme by viewModel.colorTheme.collectAsState()
    val defaultDelayMinutes by viewModel.defaultDelayMinutes.collectAsState()
    val savedContactsOnly by viewModel.savedContactsOnly.collectAsState()
    val snoozeEnabled by viewModel.snoozeEnabled.collectAsState()

    // Reply styles (setting presets)
    val replySettings by viewModel.replySettings.collectAsState()
    val lastReplyStyleId by viewModel.lastReplyStyleId.collectAsState()
    val currentStyle = replySettings?.let { ReplyStyles.matching(it) }
    val lastStyle = ReplyStyles.byId(lastReplyStyleId)
    var showStylePicker by remember { mutableStateOf(false) }
    val snoozeDurationMinutes by viewModel.snoozeDurationMinutes.collectAsState()
    val maxSnoozeCount by viewModel.maxSnoozeCount.collectAsState()
    val useSpecificTime by viewModel.useSpecificTime.collectAsState()
    val specificTimeHour by viewModel.specificTimeHour.collectAsState()
    val specificTimeMinute by viewModel.specificTimeMinute.collectAsState()
    val useTimeframe by viewModel.useTimeframe.collectAsState()
    val timeframeStartHour by viewModel.timeframeStartHour.collectAsState()
    val timeframeStartMinute by viewModel.timeframeStartMinute.collectAsState()
    val timeframeEndHour by viewModel.timeframeEndHour.collectAsState()
    val timeframeEndMinute by viewModel.timeframeEndMinute.collectAsState()
    val activeDaysOfWeek by viewModel.activeDaysOfWeek.collectAsState()

    var showTimePicker by remember {
        mutableStateOf(false)
    }

    var showTimeframeStartTimePicker by remember {
        mutableStateOf(false)
    }

    var showTimeframeEndTimePicker by remember {
        mutableStateOf(false)
    }

    val permissionsList = remember {
        val list = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_SMS
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add("android.permission.SCHEDULE_EXACT_ALARM")
        }

        list
    }

    val runtimePermissions = remember {
        permissionsList.filter {
            it != "android.permission.SCHEDULE_EXACT_ALARM"
        }
    }

    val runtimePermissionsState =
        rememberMultiplePermissionsState(runtimePermissions)

    var exactAlarmGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    alarmManager != null
                ) {
                    alarmManager.canScheduleExactAlarms()
                } else {
                    true
                }
            } else {
                true
            }
        )
    }

    var isNotificationListenerGranted by remember {
        mutableStateOf(
            NotificationManagerCompat
                .getEnabledListenerPackages(context)
                .contains(context.packageName)
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(
        lifecycleOwner,
        alarmManager
    ) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    alarmManager != null
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        exactAlarmGranted =
                            alarmManager.canScheduleExactAlarms()
                    }
                }

                isNotificationListenerGranted =
                    NotificationManagerCompat
                        .getEnabledListenerPackages(context)
                        .contains(context.packageName)
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val isPermissionGranted: (String) -> Boolean = { permission ->
        when (permission) {
            "android.permission.SCHEDULE_EXACT_ALARM" ->
                exactAlarmGranted

            else ->
                runtimePermissionsState.permissions
                    .find { it.permission == permission }
                    ?.status
                    ?.isGranted == true
        }
    }

    val allPermissionsGranted =
        permissionsList.all { isPermissionGranted(it) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 8.dp)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Global Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Reply Style Card (setting presets)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Your reply style",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            InfoButton(
                                title = "Reply styles",
                                description = "A reply style sets your timing, snooze and contact " +
                                        "settings all at once. Pick one to start, then change anything " +
                                        "below. It won't change the timing you gave specific people or groups."
                            )
                        }
                        Text(
                            text = when {
                                currentStyle != null -> currentStyle.name
                                lastStyle != null -> "Custom (started from ${lastStyle.name})"
                                else -> "Your own settings"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = currentStyle?.description
                                ?: "You've adjusted the settings below to fit you.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { showStylePicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Change style")
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = "Appearance Theme",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "SYSTEM" to "System",
                                "LIGHT" to "Light",
                                "DARK" to "Dark"
                            ).forEach { (key, label) ->
                                FilterChip(
                                    selected = colorTheme == key,
                                    onClick = {
                                        viewModel.updateColorTheme(key)
                                    },
                                    label = {
                                        Text(label)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "When to remind me",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            InfoButton(
                                title = "When to remind me",
                                description = "How long Onread waits after someone texts you before " +
                                        "reminding you to reply. People and groups can have their own timing."
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = when {
                                defaultDelayMinutes < 60 ->
                                    "$defaultDelayMinutes minutes"

                                defaultDelayMinutes % 60 == 0 ->
                                    "${defaultDelayMinutes / 60} hours"

                                else ->
                                    "${defaultDelayMinutes / 60} hr ${
                                        defaultDelayMinutes % 60
                                    } min"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        val delayOptions = remember {
                            buildList {
                                add(1)
                                add(5)
                                addAll((10..60 step 5).toList())
                                addAll((90..720 step 30).toList())
                                addAll((780..1440 step 60).toList())
                            }
                        }

                        val sliderIndex =
                            delayOptions.indexOfFirst {
                                it >= defaultDelayMinutes
                            }.coerceAtLeast(0)

                        Slider(
                            value = sliderIndex.toFloat(),
                            onValueChange = { value ->
                                val selectedIndex = value.roundToInt()

                                viewModel.updateDefaultDelayMinutes(
                                    delayOptions[selectedIndex]
                                )
                            },
                            valueRange =
                                0f..delayOptions.lastIndex.toFloat(),
                            steps = 0
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.SpaceBetween,
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Remind me at the same time each day",
                                        style =
                                            MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoButton(
                                        title = "Remind me at the same time each day",
                                        description = "Instead of waiting a set amount of time, Onread " +
                                                "reminds you at one time of day, like 8:00 PM."
                                    )
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = "Trigger reminders at a fixed time of day instead of a delay after receipt.",
                                    style =
                                        MaterialTheme.typography.bodySmall,
                                    color =
                                        MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                )
                            }

                            Switch(
                                checked = useSpecificTime,
                                onCheckedChange = {
                                    viewModel.updateUseSpecificTime(it)
                                }
                            )
                        }

                        if (useSpecificTime) {
                            Spacer(modifier = Modifier.height(16.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.SpaceBetween,
                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Remind me at",
                                        style =
                                            MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )

                                    Spacer(modifier = Modifier.height(2.dp))

                                    val displayHour =
                                        if (specificTimeHour == 0) {
                                            12
                                        } else if (specificTimeHour > 12) {
                                            specificTimeHour - 12
                                        } else {
                                            specificTimeHour
                                        }

                                    val amPm =
                                        if (specificTimeHour >= 12) {
                                            "PM"
                                        } else {
                                            "AM"
                                        }

                                    val formattedTime = String.format(
                                        LocalLocale.current.platformLocale,
                                        "%d:%02d %s",
                                        displayHour,
                                        specificTimeMinute,
                                        amPm
                                    )

                                    Text(
                                        text = formattedTime,
                                        style =
                                            MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color =
                                            MaterialTheme.colorScheme.primary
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
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement =
                            Arrangement.SpaceBetween,
                        verticalAlignment =
                            Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Only people I've saved",
                                    style =
                                        MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                InfoButton(
                                    title = "Only people I've saved",
                                    description = "When this is on, texts from numbers that aren't in " +
                                            "your contacts won't create reminders."
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = "Only trigger reminders for contacts saved in your address book.",
                                style =
                                    MaterialTheme.typography.bodySmall,
                                color =
                                    MaterialTheme.colorScheme
                                        .onSurfaceVariant
                            )
                        }

                        Switch(
                            checked = savedContactsOnly,
                            onCheckedChange = {
                                viewModel.updateSavedContactsOnly(it)
                            }
                        )
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Allowed Timeframe Window",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Restrict reminders to specific daily hours and active days.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Switch(
                                checked = useTimeframe,
                                onCheckedChange = { viewModel.updateUseTimeframe(it) }
                            )
                        }

                        if (useTimeframe) {
                            Spacer(modifier = Modifier.height(16.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Start Time",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val startDisplayHour = if (timeframeStartHour == 0) 12 else if (timeframeStartHour > 12) timeframeStartHour - 12 else timeframeStartHour
                                    val startAmPm = if (timeframeStartHour >= 12) "PM" else "AM"
                                    val formattedStartTime = String.format(
                                        LocalLocale.current.platformLocale,
                                        "%d:%02d %s",
                                        startDisplayHour,
                                        timeframeStartMinute,
                                        startAmPm
                                    )
                                    Text(
                                        text = formattedStartTime,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Button(onClick = { showTimeframeStartTimePicker = true }) {
                                    Text("Change Start")
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "End Time",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val endDisplayHour = if (timeframeEndHour == 0) 12 else if (timeframeEndHour > 12) timeframeEndHour - 12 else timeframeEndHour
                                    val endAmPm = if (timeframeEndHour >= 12) "PM" else "AM"
                                    val formattedEndTime = String.format(
                                        LocalLocale.current.platformLocale,
                                        "%d:%02d %s",
                                        endDisplayHour,
                                        timeframeEndMinute,
                                        endAmPm
                                    )
                                    Text(
                                        text = formattedEndTime,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Button(onClick = { showTimeframeEndTimePicker = true }) {
                                    Text("Change End")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "Active Days of Week",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        DaysOfWeekSelector(
                            activeDaysStr = activeDaysOfWeek,
                            onActiveDaysChanged = { viewModel.updateActiveDaysOfWeek(it) }
                        )
                    }
                }
            }

            // Notification Snooze Card
            // Follows the same layout as the "Default Reminder Delay" card:
            // a title row with a Switch, then extra options under a divider.
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Let me snooze reminders",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoButton(
                                        title = "Let me snooze reminders",
                                        description = "Adds a button to the notification so you can push " +
                                                "the reminder back for a while."
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Show a snooze action button on reminder notifications.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = snoozeEnabled,
                                onCheckedChange = { viewModel.updateSnoozeEnabled(it) }
                            )
                        }

                        if (snoozeEnabled) {
                            Spacer(modifier = Modifier.height(16.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(16.dp))

                            // --- Snooze Duration ---
                            Text(
                                text = "Snooze for",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = when {
                                    snoozeDurationMinutes < 60 ->
                                        "$snoozeDurationMinutes minutes"

                                    snoozeDurationMinutes % 60 == 0 ->
                                        "${snoozeDurationMinutes / 60} hours"

                                    else ->
                                        "${snoozeDurationMinutes / 60} hr ${snoozeDurationMinutes % 60} min"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            // Same approach as the delay slider: the slider moves
                            // through a list of options instead of raw numbers.
                            val snoozeOptions = remember {
                                buildList {
                                    add(1)
                                    add(5)
                                    addAll((10..60 step 5).toList())
                                    addAll((90..240 step 30).toList())
                                }
                            }

                            val snoozeIndex = snoozeOptions.indexOfFirst {
                                it >= snoozeDurationMinutes
                            }.coerceAtLeast(0)

                            Slider(
                                value = snoozeIndex.toFloat(),
                                onValueChange = { value ->
                                    val selectedIndex = value.roundToInt()
                                    viewModel.updateSnoozeDurationMinutes(
                                        snoozeOptions[selectedIndex]
                                    )
                                },
                                valueRange = 0f..(snoozeOptions.lastIndex).toFloat(),
                                steps = 0
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            // --- Maximum Snooze Count ---
                            Text(
                                text = "Snooze up to",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (maxSnoozeCount == 1) "1 time" else "$maxSnoozeCount times",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            val countOptions = remember { (1..5).toList() }

                            val countIndex = countOptions.indexOfFirst {
                                it >= maxSnoozeCount
                            }.coerceAtLeast(0)

                            Slider(
                                value = countIndex.toFloat(),
                                onValueChange = { value ->
                                    val selectedIndex = value.roundToInt()
                                    viewModel.updateMaxSnoozeCount(
                                        countOptions[selectedIndex]
                                    )
                                },
                                valueRange = 0f..(countOptions.lastIndex).toFloat(),
                                steps = 0
                            )
                        }
                    }
                }
            }

            // Notification Listener Permission Card (RCS & Messages)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.SpaceBetween,
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Catch chat messages (RCS)",
                                        style =
                                            MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoButton(
                                        title = "Catch chat messages (RCS)",
                                        description = "Lets Onread notice chat messages from Google Messages " +
                                                "and similar apps, not just regular texts."
                                    )
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = "Allows ONread to capture 100% of RCS text messages from Google Messages and other messaging apps.",
                                    style =
                                        MaterialTheme.typography.bodySmall,
                                    color =
                                        MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                )
                            }

                            if (isNotificationListenerGranted) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription =
                                        "Notification Access Granted",
                                    tint =
                                        MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Error,
                                    contentDescription =
                                        "Notification Access Not Granted",
                                    tint =
                                        MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }

                        if (!isNotificationListenerGranted) {
                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = {
                                    try {
                                        val intent = Intent(
                                            Settings
                                                .ACTION_NOTIFICATION_LISTENER_SETTINGS
                                        )

                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        val intent = Intent(
                                            Settings.ACTION_SETTINGS
                                        )

                                        context.startActivity(intent)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Grant Notification Access")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "What Onread needs",
                                style =
                                    MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            InfoButton(
                                title = "What Onread needs",
                                description = "Onread can't work without these. It needs them to " +
                                        "notice texts and remind you on time."
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        permissionsList.forEach { permission ->
                            val permissionName = when (permission) {
                                Manifest.permission.READ_CONTACTS ->
                                    "Read Contacts"

                                Manifest.permission.READ_SMS ->
                                    "Read SMS"

                                Manifest.permission.POST_NOTIFICATIONS ->
                                    "Post Notifications"

                                "android.permission.SCHEDULE_EXACT_ALARM" ->
                                    "Schedule Exact Alarm"

                                else ->
                                    permission
                            }

                            val granted =
                                isPermissionGranted(permission)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement =
                                    Arrangement.SpaceBetween,
                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {
                                Text(
                                    permissionName,
                                    style =
                                        MaterialTheme.typography.bodyMedium
                                )

                                if (granted) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = "Granted",
                                        tint =
                                            MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Error,
                                        contentDescription =
                                            "Not Granted",
                                        tint =
                                            MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        if (!allPermissionsGranted) {
                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = {
                                    val missingRuntime =
                                        runtimePermissionsState.permissions
                                            .asSequence()
                                            .filter {
                                                !it.status.isGranted
                                            }
                                            .map {
                                                it.permission
                                            }
                                            .toList()

                                    if (
                                        missingRuntime.isNotEmpty() &&
                                        activity != null
                                    ) {
                                        ActivityCompat.requestPermissions(
                                            activity,
                                            missingRuntime.toTypedArray(),
                                            1001
                                        )
                                    }

                                    if (
                                        Build.VERSION.SDK_INT >=
                                        Build.VERSION_CODES.S &&
                                        !exactAlarmGranted
                                    ) {
                                        try {
                                            val intent = Intent(
                                                Settings
                                                    .ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                                Uri.parse(
                                                    "package:${context.packageName}"
                                                )
                                            )

                                            context.startActivity(intent)
                                        } catch (_: Exception) {
                                            val intent = Intent(
                                                Settings
                                                    .ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse(
                                                    "package:${context.packageName}"
                                                )
                                            )
                                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Allow everything")
                            }
                        }
                    }
                }
            }

            // App Tutorial Card
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "App Tutorial",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Walk through how Onread works and check your permissions again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onReplayTutorial,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Replay Tutorial")
                        }
                    }
                }
            }
        }
    }

    // ===== Choose a reply style popup =====
    if (showStylePicker) {
        var selectedStyleId by remember { mutableStateOf(currentStyle?.id) }
        val selectedStyle = ReplyStyles.byId(selectedStyleId)

        AlertDialog(
            onDismissRequest = { showStylePicker = false },
            title = { Text("Choose a reply style") },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReplyStyles.all.forEach { style ->
                        ReplyStyleOption(
                            title = style.name,
                            description = style.description,
                            example = style.example,
                            badge = when (style) {
                                currentStyle -> "Current"
                                ReplyStyles.RECOMMENDED -> "Recommended"
                                else -> null
                            },
                            selected = selectedStyleId == style.id,
                            onClick = { selectedStyleId = style.id }
                        )
                    }

                    // Confirmation: warn before replacing customized settings.
                    if (currentStyle == null && selectedStyle != null) {
                        Text(
                            text = "This will replace your current timing, snooze and " +
                                    "contact settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    // Same rule as turning on "Remind me at the same time each day".
                    if (selectedStyle?.useSpecificTime == true && currentStyle != selectedStyle) {
                        Text(
                            text = "This style reminds you at a set time, so it also clears " +
                                    "the custom delays you gave specific people.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedStyle?.let { viewModel.applyReplyStyle(it) }
                        showStylePicker = false
                    },
                    enabled = selectedStyle != null && selectedStyle != currentStyle
                ) {
                    Text("Use this style")
                }
            },
            dismissButton = {
                TextButton(onClick = { showStylePicker = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = specificTimeHour,
            initialMinute = specificTimeMinute,
            is24Hour = false
        )

        TimePickerDialog(
            onDismissRequest = {
                showTimePicker = false
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSpecificTime(
                            timePickerState.hour,
                            timePickerState.minute
                        )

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
                    selectorColor =
                        MaterialTheme.colorScheme.primary,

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

    if (showTimeframeStartTimePicker) {
        val startTimePickerState = rememberTimePickerState(
            initialHour = timeframeStartHour,
            initialMinute = timeframeStartMinute,
            is24Hour = false
        )

        TimePickerDialog(
            onDismissRequest = { showTimeframeStartTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateTimeframeStart(startTimePickerState.hour, startTimePickerState.minute)
                        showTimeframeStartTimePicker = false
                    }
                ) { Text("OK") }
            },
            title = { Text("Select Timeframe Start Time") },
            dismissButton = {
                TextButton(onClick = { showTimeframeStartTimePicker = false }) { Text("CANCEL") }
            }
        ) {
            TimePicker(
                state = startTimePickerState,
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

    if (showTimeframeEndTimePicker) {
        val endTimePickerState = rememberTimePickerState(
            initialHour = timeframeEndHour,
            initialMinute = timeframeEndMinute,
            is24Hour = false
        )

        TimePickerDialog(
            onDismissRequest = { showTimeframeEndTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateTimeframeEnd(endTimePickerState.hour, endTimePickerState.minute)
                        showTimeframeEndTimePicker = false
                    }
                ) { Text("OK") }
            },
            title = { Text("Select Timeframe End Time") },
            dismissButton = {
                TextButton(onClick = { showTimeframeEndTimePicker = false }) { Text("CANCEL") }
            }
        ) {
            TimePicker(
                state = endTimePickerState,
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