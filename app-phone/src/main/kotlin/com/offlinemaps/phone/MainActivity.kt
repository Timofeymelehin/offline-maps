package com.offlinemaps.phone

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.offlinemaps.phone.ui.map.OfflineMapScreen
import com.offlinemaps.phone.ui.regions.OfflineRegionsScreen
import com.offlinemaps.phone.ui.saved.SavedPlacesScreen
import com.offlinemaps.phone.ui.update.UpdateScreen
import com.offlinemaps.phone.ui.theme.OfflineMapsTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OfflineMapsTheme {
                var permissionGrantTick by remember { mutableIntStateOf(0) }
                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                    ) {
                        permissionGrantTick++
                    }
                }

                LaunchedEffect(Unit) {
                    val perms = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    val missing = perms.filter { perm ->
                        ContextCompat.checkSelfPermission(this@MainActivity, perm) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isNotEmpty()) {
                        permissionLauncher.launch(missing.toTypedArray())
                    }
                }

                val navController = rememberNavController()
                val backStack by navController.currentBackStackEntryAsState()
                val route = backStack?.destination?.route ?: ROUTE_MAP

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = route == ROUTE_MAP,
                                onClick = {
                                    navController.navigate(ROUTE_MAP) {
                                        popUpTo(ROUTE_MAP) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(Icons.Default.Map, contentDescription = "Карта") },
                                label = { Text("Карта") }
                            )
                            NavigationBarItem(
                                selected = route == ROUTE_SAVED,
                                onClick = {
                                    navController.navigate(ROUTE_SAVED) {
                                        popUpTo(ROUTE_MAP) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(Icons.Default.Bookmark, contentDescription = "Места") },
                                label = { Text("Места") }
                            )
                            NavigationBarItem(
                                selected = route == ROUTE_REGIONS,
                                onClick = {
                                    navController.navigate(ROUTE_REGIONS) {
                                        popUpTo(ROUTE_MAP) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(Icons.Default.Storage, contentDescription = "Регионы") },
                                label = { Text("Регионы") }
                            )
                            NavigationBarItem(
                                selected = route == ROUTE_UPDATES,
                                onClick = {
                                    navController.navigate(ROUTE_UPDATES) {
                                        popUpTo(ROUTE_MAP) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(Icons.Default.SystemUpdate, contentDescription = "Обновления") },
                                label = { Text("Git") }
                            )
                        }
                    }
                ) { padding ->
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_MAP,
                        modifier = Modifier.padding(padding)
                    ) {
                        composable(ROUTE_MAP) {
                            OfflineMapScreen(permissionGrantTick = permissionGrantTick)
                        }
                        composable(ROUTE_SAVED) {
                            SavedPlacesScreen(
                                onOpenMap = {
                                    navController.navigate(ROUTE_MAP) {
                                        popUpTo(ROUTE_MAP) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                        composable(ROUTE_REGIONS) { OfflineRegionsScreen() }
                        composable(ROUTE_UPDATES) { UpdateScreen() }
                    }
                }
            }
        }
    }

    companion object {
        private const val ROUTE_MAP = "map"
        private const val ROUTE_SAVED = "saved"
        private const val ROUTE_REGIONS = "regions"
        private const val ROUTE_UPDATES = "updates"
    }
}
