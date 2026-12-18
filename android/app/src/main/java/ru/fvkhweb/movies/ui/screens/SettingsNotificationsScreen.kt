package ru.fvkhweb.movies.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.data.ReminderSettings
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.notifications.Reminders
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.White

/** Отдельный экран уведомлений: напоминания о фильмах и подборки. */
@Composable
fun SettingsNotificationsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ReminderSettingsStore(context) }
    val settings by store.settings.collectAsState(initial = ReminderSettings())
    var pendingToggle by remember { mutableStateOf<String?>(null) }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val toggle = pendingToggle
        pendingToggle = null
        scope.launch {
            val current = store.settings.first()
            if (granted) {
                when (toggle) {
                    "enabled" -> {
                        val next = current.copy(enabled = true)
                        store.update(next)
                        Reminders.schedule(context, next)
                    }
                    "collections" -> {
                        val next = current.copy(collections = true)
                        store.update(next)
                        Reminders.scheduleCollections(context, true)
                        Reminders.scheduleDigest(context, true)
                    }
                }
            } else if (toggle == "enabled") {
                val next = current.copy(enabled = false)
                store.update(next)
                Reminders.schedule(context, next)
            }
        }
    }

    fun needsPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 16.dp),
        ) {
            Text("УВЕДОМЛЕНИЯ", style = AppText.h2, color = White)

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 22.dp)
                    .background(Bg),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Напоминания", style = AppText.bodyBold, color = White)
                    }
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = { on ->
                            when {
                                !on -> scope.launch {
                                    val next = settings.copy(enabled = false)
                                    store.update(next)
                                    Reminders.schedule(context, next)
                                }
                                needsPermission() -> {
                                    pendingToggle = "enabled"
                                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                else -> scope.launch {
                                    val next = settings.copy(enabled = true)
                                    store.update(next)
                                    Reminders.schedule(context, next)
                                }
                            }
                        },
                    )
                }

                Row(
                    Modifier.padding(top = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Подборки", style = AppText.bodyBold, color = White)
                    }
                    Switch(
                        checked = settings.collections,
                        onCheckedChange = { on ->
                            when {
                                !on -> scope.launch {
                                    val next = settings.copy(collections = false)
                                    store.update(next)
                                    Reminders.scheduleCollections(context, false)
                                    Reminders.scheduleDigest(context, false)
                                }
                                needsPermission() -> {
                                    pendingToggle = "collections"
                                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                else -> scope.launch {
                                    val next = settings.copy(collections = true)
                                    store.update(next)
                                    Reminders.scheduleCollections(context, true)
                                    Reminders.scheduleDigest(context, true)
                                }
                            }
                        },
                    )
                }
            }
        }

        CircleButton(
            Icons.AutoMirrored.Filled.ArrowBack,
            "Назад",
            onBack,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
        )
    }
}
