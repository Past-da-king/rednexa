package com.example.rednexa.ui.composables

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.rednexa.ui.Screen

@Composable
fun BottomNav(navController: NavController) {
    BottomAppBar(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route

        BottomNavItem(navController, Screen.Friends, Icons.AutoMirrored.Filled.Chat, "Friends", currentRoute)
        BottomNavItem(navController, Screen.Channels, Icons.Filled.Group, "Channels", currentRoute)
        BottomNavItem(navController, Screen.Feed, Icons.Filled.RssFeed, "Feed", currentRoute)
        BottomNavItem(navController, Screen.Discovery, Icons.Filled.Search, "Discovery", currentRoute)
        BottomNavItem(navController, Screen.Settings, Icons.Filled.Settings, "Settings", currentRoute)
    }
}

@Composable
fun RowScope.BottomNavItem(navController: NavController, screen: Screen, icon: ImageVector, label: String, currentRoute: String?) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable { 
                if (currentRoute != screen.route) {
                    navController.navigate(screen.route) { popUpTo(Screen.Friends.route) { inclusive = screen.route == Screen.Friends.route } }
                }
             },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}