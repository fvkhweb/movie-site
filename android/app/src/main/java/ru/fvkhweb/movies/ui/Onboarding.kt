package ru.fvkhweb.movies.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yandex.authsdk.YandexAuthLoginOptions
import com.yandex.authsdk.YandexAuthOptions
import com.yandex.authsdk.YandexAuthResult
import com.yandex.authsdk.YandexAuthSdk
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.formatSyncCode
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.White

/**
 * Первый запуск и каждый апдейт: короткий экран входа.
 * Три пути — создать код, войти через Яндекс или продолжить анонимно.
 */
@Composable
fun OnboardingHost(viewModel: MainViewModel) {
    val pending by viewModel.onboardingPending.collectAsState()
    if (!pending) return

    var createdCode by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val sdk = remember { YandexAuthSdk.create(YandexAuthOptions(context)) }
    val launcher = rememberLauncherForActivityResult(sdk.contract) { result ->
        if (result is YandexAuthResult.Success) {
            viewModel.loginYandex(result.token.value)
            viewModel.markOnboardingSeen()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            OnboardingContent(
                viewModel = viewModel,
                createdCode = createdCode,
                onCreate = { createdCode = viewModel.createSyncCode() },
                onYandex = { runCatching { launcher.launch(YandexAuthLoginOptions()) } },
                onSkip = { viewModel.markOnboardingSeen() },
            )
        }
    }
}

@Composable
private fun OnboardingContent(
    viewModel: MainViewModel,
    createdCode: String?,
    onCreate: () -> Unit,
    onYandex: () -> Unit,
    onSkip: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("ЧТО ПОСМОТРЕТЬ", style = AppText.brand, color = White)
            Text("?", style = AppText.brand, color = Blue)

            if (createdCode == null) {
                Text(
                    "Сохрани свой список фильмов и заходи с любого устройства.",
                    style = AppText.bodySmall,
                    color = Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 18.dp),
                )
                PrimaryButton(
                    "Создать код",
                    onClick = onCreate,
                    modifier = Modifier.padding(top = 26.dp),
                )
                SecondaryButton(
                    "Войти через Яндекс",
                    onClick = onYandex,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    "Продолжить без регистрации",
                    style = AppText.meta,
                    color = Muted,
                    modifier = Modifier
                        .clickable(onClick = onSkip)
                        .padding(8.dp),
                )
                Spacer(Modifier.height(12.dp))
            } else {
                Text(
                    "ТВОЙ КОД",
                    style = AppText.eyebrow,
                    color = Muted,
                    modifier = Modifier.padding(top = 26.dp),
                )
                Text(
                    formatSyncCode(createdCode),
                    style = AppText.h1.copy(fontSize = 26.sp, letterSpacing = 4.sp),
                    color = White,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    "Запиши код. По нему вернёшь избранное и свои подборки на новом телефоне.",
                    style = AppText.bodySmall,
                    color = Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )
                PrimaryButton(
                    "Я сохранил код",
                    onClick = onSkip,
                    modifier = Modifier.padding(top = 22.dp),
                )
            }
        }
    }
}
