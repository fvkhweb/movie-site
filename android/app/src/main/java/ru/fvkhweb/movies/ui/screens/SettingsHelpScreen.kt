package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.White

/** Простым языком: что зачем нужно в настройках. */
@Composable
fun SettingsHelpScreen(onBack: () -> Unit) {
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
            Text("КАК ЭТО РАБОТАЕТ", style = AppText.h2, color = White)
        }

        HelpBlock(
            "Код",
            "Это твой личный ключ из 10 символов. По нему избранное и подборки " +
                "переезжают на другой телефон или на сайт. Код — как пароль: " +
                "не показывай его посторонним. Забыл — подборки останутся, но " +
                "вернуть их на новом устройстве будет нельзя.",
        )
        HelpBlock(
            "Вход через Яндекс",
            "Необязателен. Нужен, чтобы не хранить код вручную: вошёл — и твой " +
                "список сам вернулся. Мы не получаем пароль и не читаем почту, " +
                "только имя для профиля автора. Можно отвязать в любой момент — " +
                "код и избранное останутся на месте.",
        )
        HelpBlock(
            "Имя автора",
            "Подпись под подборками, которые ты публикуешь. Можешь назваться " +
                "как угодно — настоящее имя не нужно.",
        )
        HelpBlock(
            "Синхронизация",
            "Показывает код и его состояние. Если на телефоне и на сайте один код — " +
                "списки совпадают. Если коды разные, нажми «Синхронизировать» " +
                "на устройстве, где есть актуальный список.",
        )
        HelpBlock(
            "Напоминания",
            "Раз в три дня приложение напоминает про фильм из избранного, который " +
                "ты ещё не посмотрел. Отключается одним переключателем.",
        )
        HelpBlock(
            "Публикация подборок",
            "Своя подборка может остаться личной или попасть в общий раздел " +
                "«От авторов». Опубликованную можно снять в любой момент.",
        )
    }
}

@Composable
private fun HelpBlock(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        Text(title, style = AppText.bodyBold, color = White)
        Text(
            text,
            style = AppText.bodySmall,
            color = Muted,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
