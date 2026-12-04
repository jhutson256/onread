package com.example.onread.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaysOfWeekSelector(
    activeDaysStr: String,
    onActiveDaysChanged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val daysList = remember {
        listOf(
            "MON" to "Mon",
            "TUE" to "Tue",
            "WED" to "Wed",
            "THU" to "Thu",
            "FRI" to "Fri",
            "SAT" to "Sat",
            "SUN" to "Sun"
        )
    }

    val activeSet = remember(activeDaysStr) {
        activeDaysStr.split(",")
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        daysList.forEach { (code, label) ->
            val isSelected = activeSet.contains(code)
            FilterChip(
                selected = isSelected,
                onClick = {
                    val newSet = if (isSelected) {
                        if (activeSet.size > 1) activeSet - code else activeSet
                    } else {
                        activeSet + code
                    }
                    val orderedNewDays = daysList.map { it.first }.filter { newSet.contains(it) }
                    onActiveDaysChanged(orderedNewDays.joinToString(","))
                },
                label = { Text(label, style = MaterialTheme.typography.bodySmall) }
            )
        }
    }
}
