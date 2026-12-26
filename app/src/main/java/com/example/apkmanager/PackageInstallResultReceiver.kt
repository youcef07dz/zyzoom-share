package com.example.apkmanager

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class InstallEvent(
    val statusCode: Int,
    val message: String,
    val packageName: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Handles callbacks from Android PackageInstaller sessions.
 * Launches the system confirmation Activity when user confirmation is required — never auto-installs silently.
 */
class PackageInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        val pkgName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
                _events.value = InstallEvent(status, "Awaiting user confirmation to install…", pkgName)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                _events.value = InstallEvent(status, "Installation completed successfully.", pkgName)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                _events.value = InstallEvent(status, "Installation cancelled by user.", pkgName)
            }
            else -> {
                _events.value = InstallEvent(
                    status,
                    message.ifBlank { "Installation failed (code $status). Ensure unknown app installs are allowed." },
                    pkgName,
                )
            }
        }
    }

    companion object {
        private val _events = MutableStateFlow<InstallEvent?>(null)
        val events: StateFlow<InstallEvent?> = _events.asStateFlow()

        fun clearEvent() {
            _events.value = null
        }
    }
}
