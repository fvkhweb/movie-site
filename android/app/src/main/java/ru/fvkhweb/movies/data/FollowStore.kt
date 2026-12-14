package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.followsDataStore by preferencesDataStore(name = "follows")

/** Авторы, за которыми человек следит: по ним приходит уведомление о новой подборке. */
class FollowStore(private val context: Context) {

    val followed: Flow<Set<String>> = context.followsDataStore.data.map { prefs ->
        prefs[authorsKey] ?: emptySet()
    }

    suspend fun toggle(author: String) {
        val name = author.trim()
        if (name.isEmpty()) return
        context.followsDataStore.edit { prefs ->
            val current = prefs[authorsKey] ?: emptySet()
            prefs[authorsKey] = if (name in current) current - name else current + name
        }
    }

    private companion object {
        val authorsKey = stringSetPreferencesKey("authors")
    }
}
