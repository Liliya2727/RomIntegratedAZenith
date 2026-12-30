package com.android.azenithspace

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.azenithspace.ipc.RomAZenithClient

class MainActivity : ComponentActivity() {
    fun updateAppDarkTheme(isDark: Boolean) {
        // Handled by Theme.kt window insets controller
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val connected by RomAZenithClient.connected.collectAsState()
            val apiVersion by RomAZenithClient.apiVersion.collectAsState()
            val state by RomAZenithClient.deviceState.collectAsState()
            val games by RomAZenithClient.games.collectAsState()

            LaunchedEffect(Unit) {
                RomAZenithClient.refreshAll()
            }

            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "AZenith Space",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = if (connected) {
                                "Daemon connected (AIDL v$apiVersion) • profile=${state.profile} • games=${games.size}"
                            } else {
                                "Waiting for vendor.azenith.IAZenithService/default"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
