package ru.fvkhweb.movies.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.yandex.authsdk.YandexAuthLoginOptions
import com.yandex.authsdk.YandexAuthOptions
import com.yandex.authsdk.YandexAuthResult
import com.yandex.authsdk.YandexAuthSdk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.data.ReminderSettings
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.notifications.Reminders
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.SyncStatus
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.formatSyncCode
import ru.fvkhweb.movies.ui.normalizeSyncCode
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bad
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Good
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.White

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenNotifications: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ReminderSettingsStore(context) }
    val settings by store.settings.collectAsState(initial = ReminderSettings())
    var note by remember { mutableStateOf<String?>(null) }

    val syncCode by viewModel.syncCode.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    val compactGrid by viewModel.compactGrid.collectAsState()

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scope.launch {
            val next = settings.copy(enabled = granted)
            store.update(next)
            Reminders.schedule(context, next)
            Reminders.scheduleEveningPick(context, next.enabled && next.eveningPick, next.hour)
            Reminders.schedulePremiere(context, next.enabled && next.premieres)
            note = if (granted) null else "Без разрешения уведомления не придут"
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 16.dp),
    ) {
        Text("НАСТРОЙКИ", style = AppText.h2, color = White)


        SettingsLabel("АККАУНТ", help = onOpenHelp, first = true)
        AccountSection(viewModel = viewModel, onNote = { note = it })

        SettingsLabel("СИНХРОНИЗАЦИЯ С САЙТОМ", help = onOpenHelp)
        // Поле кода поднимается над клавиатурой: она перекрывала его, и
        // человек не видел, что печатает.
        val syncRequester = remember { BringIntoViewRequester() }
        Box(Modifier.bringIntoViewRequester(syncRequester)) {
            SyncSection(
                status = syncStatus,
                code = syncCode,
                onConnect = viewModel::connectSync,
                onCreate = viewModel::createSyncCode,
                onDisconnect = viewModel::disconnectSync,
                onSyncNow = viewModel::syncNow,
                onFieldFocus = {
                    scope.launch {
                        delay(150)
                        syncRequester.bringIntoView()
                    }
                },
            )
        }

        SettingsLabel("УВЕДОМЛЕНИЯ")
        SettingsCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenNotifications),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Напоминания и подборки", style = AppText.bodyBold, color = White)
                    Text(
                        "Когда напоминать о фильмах и новых подборках",
                        style = AppText.bodySmall,
                        color = Muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text("Настроить", style = AppText.meta, color = Blue2)
            }
        }

        SettingsLabel("ВИД")
        SettingsCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Компактная сетка",
                    style = AppText.bodyBold,
                    color = White,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = compactGrid,
                    onCheckedChange = viewModel::setCompactGrid,
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .clickable { viewModel.editTaste() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Вкусы для «Для вас»",
                    style = AppText.bodyBold,
                    color = White,
                    modifier = Modifier.weight(1f),
                )
                Text("Изменить", style = AppText.meta, color = Blue2)
            }
        }

        SettingsLabel("ДОКУМЕНТЫ")
        Column(Modifier.padding(top = 2.dp)) {
            DocumentLink("Политика конфиденциальности", PRIVACY_URL)
            DocumentLink("Пользовательское соглашение", TERMS_URL, Modifier.padding(top = 10.dp))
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

@Composable
private fun AccountSection(viewModel: MainViewModel, onNote: (String?) -> Unit) {
    val context = LocalContext.current
    val linked by viewModel.yandexLinked.collectAsState()
    val yandexName by viewModel.yandexName.collectAsState()
    val authorName by viewModel.authorName.collectAsState()

    val sdk = remember { YandexAuthSdk.create(YandexAuthOptions(context)) }
    var draft by remember(authorName) { mutableStateOf(authorName) }
    val launcher = rememberLauncherForActivityResult(sdk.contract) { result ->
        when (result) {
            is YandexAuthResult.Success -> {
                onNote("Входим…")
                viewModel.loginYandex(result.token.value)
            }
            YandexAuthResult.Cancelled -> onNote("Вход отменён")
            is YandexAuthResult.Failure -> onNote("Яндекс не пустил: ${result.exception.message.orEmpty().take(60)}")
        }
    }

    val notice by viewModel.notice.collectAsState()
    LaunchedEffect(notice) {
        notice?.let {
            onNote(it)
            viewModel.clearNotice()
        }
    }

    SettingsCard {
        if (linked) {
            Text("Яндекс привязан", style = AppText.bodyBold, color = White)
            Text(
                yandexName.ifBlank { "Аккаунт Яндекса" },
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(Modifier.padding(top = 12.dp)) {
                SecondaryButton("Отвязать", { viewModel.unlinkYandex() })
            }
        } else {
            Text("Вход в приложение", style = AppText.bodyBold, color = White)
            Row(Modifier.padding(top = 12.dp)) {
                SecondaryButton("Войти через Яндекс", {
                    runCatching {
                        launcher.launch(YandexAuthLoginOptions())
                    }.onFailure { onNote("Яндекс SDK: ${it.message?.take(60)}") }
                })
            }
        }

        Text(
            "Имя автора подборок",
            style = AppText.meta,
            color = Muted,
            modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
        )
        BasicTextField(
            value = draft,
            onValueChange = { draft = it.take(40) },
            singleLine = true,
            textStyle = AppText.body.copy(color = White),
            cursorBrush = SolidColor(Blue2),
            keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onDone = { if (draft.trim() != authorName) viewModel.changeAuthorName(draft) },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF10141B))
                .border(1.dp, Line, RoundedCornerShape(9.dp))
                .padding(horizontal = 12.dp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (authorName.isEmpty()) {
                        Text("Например, «КиноМаньяк»", style = AppText.body, color = Color(0xFF667080))
                    }
                    inner()
                }
            },
        )
        if (draft.trim() != authorName) {
            Row(Modifier.padding(top = 10.dp)) {
                SecondaryButton("Сохранить", { viewModel.changeAuthorName(draft) }, active = true)
            }
        }
    }
}

@Composable
private fun SettingsLabel(text: String, first: Boolean = false, help: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = if (first) 26.dp else 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = AppText.eyebrow.copy(fontSize = 9.5.sp),
            color = Muted,
            modifier = Modifier.weight(1f),
        )
        if (help != null) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .border(1.dp, Line, CircleShape)
                    .clickable(onClick = help),
                contentAlignment = Alignment.Center,
            ) {
                Text("?", style = AppText.meta.copy(fontSize = 10.sp), color = Muted)
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Panel)
            .border(1.dp, Line, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        content()
    }
}

@Composable
private fun SyncSection(
    status: SyncStatus,
    code: String?,
    onConnect: (String) -> Boolean,
    onCreate: () -> String,
    onDisconnect: () -> Unit,
    onSyncNow: () -> Unit,
    onFieldFocus: () -> Unit = {},
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    // Код, только что созданный на этом телефоне: показываем крупно, чтобы продиктовать на ПК.
    var created by remember { mutableStateOf<String?>(null) }
    val shown = code ?: created

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusDot(status)),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                statusText(status),
                style = AppText.meta,
                color = if (status == SyncStatus.ERROR) Bad else Color(0xFFC6CCD5),
                modifier = Modifier.weight(1f),
            )
        }

        if (shown == null) {
            CodeField(
                value = input,
                onValueChange = {
                    input = normalizeSyncCode(it).take(10)
                    error = ""
                },
                modifier = Modifier
                    .padding(top = 12.dp)
                    .onFocusChanged { if (it.isFocused) onFieldFocus() },
            )
            if (error.isNotEmpty()) {
                Text(
                    error,
                    style = AppText.bodySmall,
                    color = Bad,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrimaryButton(
                    text = "Подключить",
                    onClick = {
                        if (onConnect(input)) {
                            input = ""
                        } else {
                            error = "Код — 10 символов, например K7F2-9QLM"
                        }
                    },
                )
                SecondaryButton(
                    text = "Создать код",
                    onClick = { created = onCreate() },
                )
            }
        } else {
            Text(
                "КОД ПАРЫ",
                style = AppText.eyebrow.copy(fontSize = 9.sp),
                color = Muted,
                modifier = Modifier.padding(top = 14.dp),
            )
            Text(
                formatSyncCode(shown),
                style = AppText.h1.copy(fontSize = 22.sp, letterSpacing = 3.sp),
                color = White,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton(text = "Синхронизировать", onClick = onSyncNow)
                Spacer(Modifier.weight(1f))
                Text(
                    "Отключить",
                    style = AppText.eyebrow,
                    color = Muted,
                    modifier = Modifier
                        .clickable {
                            created = null
                            onDisconnect()
                        }
                        .padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun CodeField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(9.dp)
    BasicTextField(
        value = if (value.length > 5) "${value.take(5)}-${value.drop(5)}" else value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = AppText.bodyBold.copy(color = White, fontSize = 17.sp, letterSpacing = 3.sp),
        cursorBrush = SolidColor(Blue2),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii,
        ),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(shape)
                    .background(Color(0xFF10141B))
                    .border(1.dp, if (value.isEmpty()) Line else Blue2.copy(alpha = 0.8f), shape)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        "K7F2-9QLM",
                        style = AppText.bodyBold.copy(fontSize = 17.sp, letterSpacing = 3.sp),
                        color = Color(0xFF667080),
                        textAlign = TextAlign.Start,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun DocumentLink(text: String, url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Text(
        text,
        style = AppText.bodySmall,
        color = Muted,
        textDecoration = TextDecoration.Underline,
        modifier = modifier.clickable {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        },
    )
}

private fun statusText(status: SyncStatus): String = when (status) {
    SyncStatus.OFF -> "Синхронизация не подключена"
    SyncStatus.IDLE -> "Готово к обмену"
    SyncStatus.SYNCING -> "Синхронизируем…"
    SyncStatus.OK -> "Синхронизировано"
    SyncStatus.ERROR -> "Не удалось связаться — попробуй ещё раз"
}

private fun statusDot(status: SyncStatus): Color = when (status) {
    SyncStatus.OFF -> Muted
    SyncStatus.IDLE, SyncStatus.OK -> Good
    SyncStatus.SYNCING -> Blue2
    SyncStatus.ERROR -> Bad
}

private const val PRIVACY_URL = "https://xn----7sbmqbckshk.xn--p1ai/privacy"
private const val TERMS_URL = "https://xn----7sbmqbckshk.xn--p1ai/terms"
