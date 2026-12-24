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

/** Отдельный экран уведомлений: о фильмах и о подборках. */
@Composable
fun SettingsNotificationsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ReminderSettingsStore(context) }
    val settings by store.settings.collectAsState(initial = ReminderSettings())

    fun needsPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun applyAll(next: ReminderSettings) {
        Reminders.schedule(context, next)
        Reminders.scheduleEveningPick(context, next.enabled && next.eveningPick, next.hour)
        Reminders.schedulePremiere(context, next.enabled && next.premieres)
        Reminders.scheduleCollections(context, next.collections)
        Reminders.cancelDigest(context)
    }

    fun save(next: ReminderSettings) {
        scope.launch {
            store.update(next)
            applyAll(next)
        }
    }

    // Разрешение спрашиваем один раз при включении; при отказе переключатель не включаем.
    var pendingToggle by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scope.launch {
                val current = store.settings.first()
                val next = when (pendingToggle) {
                    "films" -> current.copy(
                        enabled = true,
                        eveningPick = true,
                        premieres = true,
                    )
                    "collections" -> current.copy(collections = true)
                    else -> current
                }
                store.update(next)
                applyAll(next)
            }
        }
        pendingToggle = null
    }

    fun toggle(key: String, checked: Boolean) {
        val next = when (key) {
            "films" -> settings.copy(
                enabled = checked,
                eveningPick = checked,
                premieres = checked,
            )
            "collections" -> settings.copy(collections = checked)
            else -> settings
        }
        if (checked && needsPermission()) {
            pendingToggle = key
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            save(next)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 16.dp),
        ) {
            Text("УВЕДОМЛЕНИЯ", style = AppText.h2, color = White)

            ToggleRow(
                title = "О фильмах",
                checked = settings.enabled,
                modifier = Modifier.padding(top = 28.dp),
                onChange = { toggle("films", it) },
            )
            ToggleRow(
                title = "О подборках",
                checked = settings.collections,
                modifier = Modifier.padding(top = 22.dp),
                onChange = { toggle("collections", it) },
            )
        }

        CircleButton(
            Icons.AutoMirrored.Filled.ArrowBack,
            "Назад",
            onBack,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = AppText.bodyBold,
            color = White,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
        )
    }
}
