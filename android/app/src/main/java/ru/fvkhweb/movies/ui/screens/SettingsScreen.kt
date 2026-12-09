package ru.fvkhweb.movies.ui.screens

import android.Manifest
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.clickable
import android.net.Uri
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.data.ReminderSettings
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.notifications.Reminders
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.White

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ReminderSettingsStore(context) }
    val settings by store.settings.collectAsState(initial = ReminderSettings())
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scope.launch { saveReminders(store, context, settings.copy(enabled = true)) }
        } else {
            note = "Без разрешения уведомления не придут"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack)
            Spacer(Modifier.width(12.dp))
            Text("НАСТРОЙКИ", style = AppText.h2, color = White)
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Panel)
                .border(1.dp, Line, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Напоминания", style = AppText.bodyBold, color = White)
                Text(
                    "Раз в три дня днём — про случайный фильм из избранного",
                    style = AppText.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Switch(
                checked = settings.enabled,
                onCheckedChange = { on ->
                    note = null
                    when {
                        !on -> scope.launch {
                            saveReminders(store, context, settings.copy(enabled = false))
                        }
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED ->
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else -> scope.launch {
                            saveReminders(store, context, settings.copy(enabled = true))
                        }
                    }
                },
            )
        }

        if (settings.enabled) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.Start,
            ) {
                TextButton(
                    onClick = {
                        if (busy) return@TextButton
                        busy = true
                        scope.launch {
                            val posted = Reminders.preview(context)
                            busy = false
                            note = if (posted) {
                                "Уведомление отправлено"
                            } else {
                                "Сначала добавьте фильм в избранное"
                            }
                        }
                    },
                ) {
                    Text("ПРОВЕРИТЬ УВЕДОМЛЕНИЕ", style = AppText.eyebrow, color = Blue2)
                }
            }
        }

        note?.let {
            Text(
                it,
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        fun open(url: String) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        }

        Text(
            "Политика конфиденциальности",
            style = AppText.bodySmall,
            color = Muted,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .padding(top = 28.dp)
                .clickable { open(PRIVACY_URL) },
        )
        Text(
            "Пользовательское соглашение",
            style = AppText.bodySmall,
            color = Muted,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .padding(top = 10.dp)
                .clickable { open(TERMS_URL) },
        )
    }
}

private const val PRIVACY_URL = "https://xn----7sbmqbckshk.xn--p1ai/privacy"
private const val TERMS_URL = "https://xn----7sbmqbckshk.xn--p1ai/terms"

private suspend fun saveReminders(
    store: ReminderSettingsStore,
    context: Context,
    settings: ReminderSettings,
) {
    store.update(settings)
    Reminders.schedule(context, settings)
}
