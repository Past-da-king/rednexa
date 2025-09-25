package com.example.rednexa

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.rednexa.ui.AppNavigation
import com.example.rednexa.ui.theme.RednexaTheme

import com.example.rednexa.background.ServiceManager
import androidx.activity.compose.BackHandler

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ServiceManager(this).startBackgroundService()
        setContent {
            RednexaTheme {
                BackHandler(enabled = true) {
                    // This empty BackHandler will register the OnBackInvokedCallback
                    // and suppress the warning without changing default back behavior.
                    // The NavController will still handle back navigation.
                }
                // A surface container using the 'background' color from the theme
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation()
                }
            }
        }
    }
}
