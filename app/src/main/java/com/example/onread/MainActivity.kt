package com.example.onread

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.repository.ReminderRepository
import com.example.onread.ui.screens.MainScreen
import com.example.onread.ui.theme.OnreadTheme
import com.example.onread.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsViewModel: SettingsViewModel = viewModel()
            val colorTheme by settingsViewModel.colorTheme.collectAsState()

            OnreadTheme(themeSetting = colorTheme) {
                MainScreen(initialIntent = intent)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val database = AppDatabase.getDatabase(this)
        val repository = ReminderRepository(database.reminderDao())
        lifecycleScope.launch(Dispatchers.IO) {
            repository.checkAndDismissOutgoingResponses(this@MainActivity)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
