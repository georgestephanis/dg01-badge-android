package com.dg01.badge

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.dg01.badge.ui.BadgeViewModel
import com.dg01.badge.ui.Dg01AppShell
import com.dg01.badge.ui.Dg01BadgeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: BadgeViewModel by viewModels()
    private val hasBlePermissionsState = mutableStateOf(false)

    private val requiredBlePermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasBlePermissionsState.value = checkBlePermissions()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasBlePermissionsState.value = checkBlePermissions()

        setContent {
            Dg01BadgeTheme {
                Dg01AppShell(
                    viewModel = viewModel,
                    hasBlePermissions = hasBlePermissionsState.value,
                    onRequestPermissions = {
                        permissionLauncher.launch(requiredBlePermissions)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasBlePermissionsState.value = checkBlePermissions()
    }

    private fun checkBlePermissions(): Boolean =
        requiredBlePermissions.all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
}
