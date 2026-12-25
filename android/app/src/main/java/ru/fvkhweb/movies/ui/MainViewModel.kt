package ru.fvkhweb.movies.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.security.SecureRandom
import java.text.Collator
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import ru.fvkhweb.movies.AppContainer
import ru.fvkhweb.movies.BuildConfig
import ru.fvkhweb.movies.analytics.Analytics
import ru.fvkhweb.movies.data.CatalogRepository
import ru.fvkhweb.movies.data.CatalogState
import ru.fvkhweb.movies.data.AccountStore
import ru.fvkhweb.movies.data.AuthorApi
import ru.fvkhweb.movies.data.FavoritesStore
import ru.fvkhweb.movies.data.FeedCache
import ru.fvkhweb.movies.data.FeedCollection
import ru.fvkhweb.movies.data.FollowStore
import ru.fvkhweb.movies.data.ForYouDecision
import ru.fvkhweb.movies.data.ForYouEngine
import ru.fvkhweb.movies.data.ForYouFeed
import ru.fvkhweb.movies.data.ForYouStore
import ru.fvkhweb.movies.data.SignalKind
import ru.fvkhweb.movies.data.SyncApi
import ru.fvkhweb.movies.data.UserCollection
import ru.fvkhweb.movies.data.UserCollectionsStore
import ru.fvkhweb.movies.data.UserSignalsStore
import ru.fvkhweb.movies.data.Taste
import ru.fvkhweb.movies.data.TasteStore
import ru.fvkhweb.movies.data.ViewSettingsStore
import ru.fvkhweb.movies.data.model.Movie

/** Состояние синхронизации избранного: от него зависит плашка на экране списка. */
enum class SyncStatus { OFF, IDLE, SYNCING, OK, ERROR }

private const val SYNC_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/** Лента подборок считается свежей 10 минут; дальше тихо обновляется в фоне. */
private const val FEED_TTL_MS = 10L * 60 * 1000

/** Сколько карточек держим в колоде «Для вас» и за сколько до конца докидываем хвост. */
private const val FOR_YOU_DECK_LIMIT = 120
private const val FOR_YOU_TAIL_MARGIN = 15

fun normalizeSyncCode(raw: String): String = raw.uppercase().filter { it.isLetterOrDigit() }

fun isValidSyncCode(code: String): Boolean =
    code.length == 10 && code.all { it in SYNC_ALPHABET }

fun formatSyncCode(code: String): String =
    if (code.length == 10) "${code.take(5)}-${code.drop(5)}" else code


enum class SortType(val label: String) {
    POPULARITY("Популярные"),
    RATING("Рейтинг"),
    KP_RATING("Рейтинг КП"),
    YEAR_DESC("Новые"),
    YEAR_ASC("Старые"),
    TITLE("По алфавиту"),
    RUNTIME("Длительность"),
}

data class FilterState(
    val query: String = "",
    val genre: Int? = null,
    val excludeGenre: Int? = null,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val ratingMin: Int? = null,
    /** true — только вышедшие, false — только те, что ещё не вышли, null — все. */
    val released: Boolean? = null,
    val sort: SortType = SortType.POPULARITY,
    val actor: String? = null,
    val countryInclude: Set<String> = emptySet(),
    val countryExclude: Set<String> = emptySet(),
) {
    val activeFilters: Int
        get() = listOfNotNull(genre, excludeGenre, yearFrom, yearTo, ratingMin, released).size

    val countryCount: Int
        get() = countryInclude.size + countryExclude.size
}

class MainViewModel(
    private val repository: CatalogRepository,
    private val favoritesStore: FavoritesStore,
    private val syncApi: SyncApi,
    private val collectionsStore: UserCollectionsStore,
    private val accountStore: AccountStore,
    private val authorApi: AuthorApi,
    private val viewSettings: ViewSettingsStore,
    private val tasteStore: TasteStore,
    private val followStore: FollowStore,
    private val forYouStore: ForYouStore,
    private val feedCache: FeedCache,
    private val signalsStore: UserSignalsStore,
) : ViewModel() {

    val catalog: StateFlow<CatalogState> = repository.state

    /** Компактная сетка «только постеры» — общая настройка для всех разделов. */
    val compactGrid: StateFlow<Boolean> = viewSettings.compact

    /** Вкусы: жанры и десятилетия для ленты «Для вас». */
    val taste: StateFlow<Taste> = tasteStore.taste
        .stateIn(viewModelScope, SharingStarted.Eagerly, Taste())

    private val _forYouFeed = MutableStateFlow(ForYouFeed())

    /** Сохранённая лента «Для вас»: колода, позиция и история свайпов. */
    val forYouFeed: StateFlow<ForYouFeed> = _forYouFeed.asStateFlow()

    private val forYouMutex = Mutex()

    private suspend fun forYouTasteSignature(): String {
        val current = tasteStore.taste.first()
        return current.genres.sorted().joinToString(",") +
            "|" + current.decades.sorted().joinToString(",")
    }

    private suspend fun buildForYouDeck(
        catalog: CatalogState,
        salt: Int,
        limit: Int,
    ): List<Long> {
        val taste = tasteStore.taste.first()
        val favorites = favoritesStore.ids.first()
        val watched = favoritesStore.watched.first()
        val collections = collectionsStore.items.first()
        val liked = accountStore.liked.first()
        val skippedIds = forYouStore.readSkipped()
        val dislikedIds = forYouStore.readDisliked()
        val shown = forYouStore.readShown()
        val signals = signalsStore.read()
        val feedNow = _feed.value
        val today = LocalDate.now().toEpochDay()
        val picked = withContext(Dispatchers.Default) {
            ForYouEngine.build(
                state = catalog,
                taste = taste,
                favorites = favorites,
                watched = watched,
                feed = feedNow,
                likedIds = liked,
                collections = collections,
                skipped = skippedIds,
                disliked = dislikedIds,
                shown = shown,
                today = today,
                salt = salt,
                limit = limit,
                signals = signals,
            )
        }
        return picked.map { it.id }
            .filter { it !in favorites && it !in skippedIds && it !in dislikedIds }
    }

    /** Докидывает хвост колоды, когда карточки подходят к концу. */
    private suspend fun extendForYouTail(feed: ForYouFeed) {
        val catalog = repository.state.value
        if (catalog.movies.isEmpty()) return
        if (feed.cursor < feed.deck.size - FOR_YOU_TAIL_MARGIN) return
        val known = feed.deck.toSet()
        val fresh = buildForYouDeck(
            catalog,
            salt = 0,
            limit = feed.deck.size + FOR_YOU_DECK_LIMIT,
        ).filter { it !in known }
        if (fresh.isNotEmpty()) {
            val extended = feed.copy(deck = feed.deck + fresh)
            forYouStore.saveFeed(extended)
            _forYouFeed.value = extended
        }
    }

    /**
     * Актуализирует ленту «Для вас». Колода — снимок, который не меняется
     * от каждого захода в раздел:
     * - пересобирается целиком, если вкусы изменились в настройках или колода пуста;
     * - когда карточки подходят к концу, в хвост докидываются свежие рекомендации
     *   с учётом новых избранных и пропусков;
     * - пропуски живут 14 дней, после чего фильм снова может попасть в ленту.
     */
    fun ensureForYouFeed() {
        viewModelScope.launch {
            forYouMutex.withLock {
                val catalog = repository.state.value
                if (catalog.movies.isEmpty()) return@withLock
                forYouStore.pruneExpiredSkips()
                val today = LocalDate.now().toEpochDay()
                val sig = forYouTasteSignature()
                val saved = forYouStore.readFeed()
                if (_forYouFeed.value != saved) _forYouFeed.value = saved
                // Новый день — свежая колода с учётом всех действий: лента
                // следует за текущими предпочтениями, а не живёт месяцами.
                if (saved.deck.isEmpty() || saved.tasteSig != sig || saved.day != today) {
                    val deck = buildForYouDeck(catalog, salt = 0, limit = FOR_YOU_DECK_LIMIT)
                    val initial = ForYouFeed(
                        deck = deck,
                        cursor = 0,
                        history = emptyList(),
                        day = today,
                        tasteSig = sig,
                    )
                    forYouStore.saveFeed(initial)
                    _forYouFeed.value = initial
                    return@withLock
                }
                extendForYouTail(saved.copy(tasteSig = sig))
            }
        }
    }

    /** Свайп или кнопка в ленте «Для вас»: вправо — в избранное, влево — пропуск на 14 дней. */
    fun swipeForYou(movieId: Long, liked: Boolean) {
        // Сдвигаем курсор сразу в памяти: следующая карточка появляется без задержки,
        // а запись в DataStore и пересчёт хвоста идут следом.
        val current = forYouFeed.value
        val position = current.cursor + 1
        if (current.deck.getOrNull(current.cursor) == movieId) {
            _forYouFeed.value = current.copy(
                cursor = current.cursor + 1,
                history = current.history + ForYouDecision(movieId, liked),
            )
        }
        viewModelScope.launch {
            forYouMutex.withLock {
                val saved = forYouStore.readFeed()
                if (saved.deck.getOrNull(saved.cursor) == movieId) {
                    val updated = saved.copy(
                        cursor = saved.cursor + 1,
                        history = saved.history + ForYouDecision(movieId, liked),
                    )
                    forYouStore.saveFeed(updated)
                    _forYouFeed.value = updated
                    signalsStore.record(if (liked) SignalKind.LIKE else SignalKind.SKIP, movieId)
                    Analytics.forYou(if (liked) "like" else "skip", movieId, position)
                    if (liked) {
                        if (movieId !in favoritesStore.ids.first()) {
                            Analytics.favorite(movieId, true)
                            favoritesStore.toggle(movieId)
                            scheduleSync()
                        }
                    } else {
                        forYouStore.skip(movieId)
                    }
                    extendForYouTail(updated)
                }
            }
        }
    }

    /** «Не интересно»: сильный минус и скрытие фильма на 180 дней. */
    fun dislikeForYou(movieId: Long) {
        val current = forYouFeed.value
        val position = current.cursor + 1
        if (current.deck.getOrNull(current.cursor) == movieId) {
            _forYouFeed.value = current.copy(
                cursor = current.cursor + 1,
                history = current.history + ForYouDecision(movieId, liked = false, disliked = true),
            )
        }
        viewModelScope.launch {
            forYouMutex.withLock {
                val saved = forYouStore.readFeed()
                if (saved.deck.getOrNull(saved.cursor) == movieId) {
                    val updated = saved.copy(
                        cursor = saved.cursor + 1,
                        history = saved.history + ForYouDecision(movieId, liked = false, disliked = true),
                    )
                    forYouStore.saveFeed(updated)
                    _forYouFeed.value = updated
                    signalsStore.record(SignalKind.DISLIKE, movieId)
                    Analytics.forYou("dislike", movieId, position)
                    forYouStore.dislike(movieId)
                    extendForYouTail(updated)
                }
            }
        }
    }

    /** Пролистать карточку вниз без решения: идём дальше, но пишем слабый минус. */
    fun advanceForYou() {
        val current = forYouFeed.value
        if (current.cursor < current.deck.size) {
            _forYouFeed.value = current.copy(cursor = current.cursor + 1)
        }
        viewModelScope.launch {
            forYouMutex.withLock {
                val saved = forYouStore.readFeed()
                if (saved.cursor < saved.deck.size) {
                    val skippedId = saved.deck.getOrNull(saved.cursor)
                    val updated = saved.copy(cursor = saved.cursor + 1)
                    forYouStore.saveFeed(updated)
                    _forYouFeed.value = updated
                    if (skippedId != null) {
                        signalsStore.record(SignalKind.ADVANCE, skippedId)
                        Analytics.forYou("advance", skippedId, saved.cursor + 1)
                    }
                }
            }
        }
    }

    /** Запоминает показ карточки: она не вернётся наверх при следующей сборке. */
    fun markForYouShown(movieId: Long) {
        viewModelScope.launch { forYouStore.markShown(movieId) }
    }

    /** «Вернуть»: откатывает последний свайп, скрытие и сигнал профиля. */
    fun undoForYou() {
        val current = forYouFeed.value
        val lastNow = current.history.lastOrNull()
        if (lastNow != null) {
            val index = current.deck.indexOf(lastNow.movieId)
            _forYouFeed.value = if (index >= 0) {
                current.copy(cursor = index, history = current.history.dropLast(1))
            } else {
                current.copy(cursor = (current.cursor - 1).coerceAtLeast(0), history = current.history.dropLast(1))
            }
        }
        viewModelScope.launch {
            forYouMutex.withLock {
                val saved = forYouStore.readFeed()
                val last = saved.history.lastOrNull() ?: return@withLock
                val index = saved.deck.indexOf(last.movieId)
                val cursor = if (index >= 0) index else (saved.cursor - 1).coerceAtLeast(0)
                val updated = saved.copy(cursor = cursor, history = saved.history.dropLast(1))
                forYouStore.saveFeed(updated)
                _forYouFeed.value = updated
                when {
                    last.liked -> {
                        if (last.movieId in favoritesStore.ids.first()) {
                            favoritesStore.toggle(last.movieId)
                            scheduleSync()
                        }
                        signalsStore.removeLast(SignalKind.LIKE, last.movieId)
                    }
                    last.disliked -> {
                        forYouStore.undislike(last.movieId)
                        signalsStore.removeLast(SignalKind.DISLIKE, last.movieId)
                    }
                    else -> {
                        forYouStore.unskip(last.movieId)
                        signalsStore.removeLast(SignalKind.SKIP, last.movieId)
                    }
                }
                Analytics.forYou("undo", last.movieId, cursor + 1)
            }
        }
    }

    /** «Обновить подборку»: заново собирает колоду с нуля. */
    fun refreshForYou() {
        viewModelScope.launch {
            forYouMutex.withLock {
                val catalog = repository.state.value
                if (catalog.movies.isEmpty()) return@withLock
                val today = LocalDate.now().toEpochDay()
                val sig = forYouTasteSignature()
                val salt = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
                val deck = buildForYouDeck(catalog, salt = salt, limit = FOR_YOU_DECK_LIMIT)
                val fresh = ForYouFeed(
                    deck = deck,
                    cursor = 0,
                    history = emptyList(),
                    day = today,
                    tasteSig = sig,
                )
                forYouStore.saveFeed(fresh)
                _forYouFeed.value = fresh
                Analytics.forYouRefresh()
            }
        }
    }

    /** Авторы, за которыми следим. */
    val followedAuthors: StateFlow<Set<String>> = followStore.followed
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggleFollowAuthor(name: String) {
        viewModelScope.launch { followStore.toggle(name) }
    }

    val tastePending: StateFlow<Boolean> = tasteStore.taste
        .map { !it.done }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun saveTaste(genres: Set<Int>, decades: Set<Int>) {
        viewModelScope.launch { tasteStore.save(genres, decades) }
    }

    fun skipTaste() {
        viewModelScope.launch { tasteStore.skip() }
    }

    fun editTaste() {
        viewModelScope.launch { tasteStore.reopen() }
    }

    fun setCompactGrid(value: Boolean) = viewSettings.setCompact(value)

    val favorites: StateFlow<Set<Long>> = favoritesStore.ids.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptySet(),
    )

    /** Избранное в порядке добавления: свежие сверху. */
    val favoriteOrder: StateFlow<List<Long>> = favoritesStore.order.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptyList(),
    )

    /** Просмотренное в порядке отметки: свежие сверху. */
    val watchedOrder: StateFlow<List<Long>> = favoritesStore.watchedOrder.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptyList(),
    )

    /** Отметки «просмотрено» внутри избранного. */
    val watched: StateFlow<Set<Long>> = favoritesStore.watched.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptySet(),
    )

    /** Личные подборки пользователя: свежие сверху. */
    val userCollections: StateFlow<List<UserCollection>> = collectionsStore.items.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptyList(),
    )

    val yandexLinked: StateFlow<Boolean> = accountStore.linked
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val yandexName: StateFlow<String> = accountStore.yandexName
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val authorName: StateFlow<String> = accountStore.authorName
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val likedIds: StateFlow<Set<String>> = accountStore.liked
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Показывать ли экран входа: только один раз на установку, не после обновлений. */
    val onboardingPending: StateFlow<Boolean> = accountStore.onboardingVersion
        .map { it == 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun markOnboardingSeen() {
        viewModelScope.launch { accountStore.markOnboardingSeen(BuildConfig.VERSION_CODE) }
    }

    private val _feed = MutableStateFlow<List<FeedCollection>>(emptyList())
    val feed: StateFlow<List<FeedCollection>> = _feed.asStateFlow()

    private val _feedLoading = MutableStateFlow(false)
    val feedLoading: StateFlow<Boolean> = _feedLoading.asStateFlow()

    private var feedJob: Job? = null
    private var feedRequest = 0
    private var feedLoadedAt = 0L

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun clearNotice() {
        _notice.value = null
    }

    /** Вход через Яндекс: сервер возвращает код синхронизации, который уже был у человека. */
    fun loginYandex(token: String) {
        viewModelScope.launch {
            try {
                val local = _syncCode.value
                val profile = authorApi.login(token, local)
                if (local != null && local != profile.syncCode) {
                    runCatching { syncApi.merge(local, profile.syncCode) }
                } else if (local == null) {
                    runCatching { syncApi.sync(profile.syncCode, favoritesStore.readMap()) }
                }
                favoritesStore.setCode(profile.syncCode)
                _syncCode.value = profile.syncCode
                _syncStatus.value = SyncStatus.IDLE
                accountStore.link(profile.name)
                // Возвращаем опубликованные подборки: после переустановки они остались на сервере.
                runCatching { authorApi.mine(AuthorApi.authorKey(profile.syncCode)) }.onSuccess { items ->
                    collectionsStore.importPublished(
                        items.map {
                            UserCollection(
                                id = it.id,
                                title = it.title,
                                description = it.description,
                                movieIds = it.movieIds,
                                published = true,
                            )
                        },
                    )
                }
                syncOnce()
                _notice.value = "Яндекс привязан"
            } catch (error: Exception) {
                _notice.value = "Не удалось войти: ${error.message?.take(60)}"
            }
        }
    }

    fun unlinkYandex() {
        viewModelScope.launch {
            accountStore.unlink()
            _notice.value = "Яндекс отвязан. Код синхронизации остался."
        }
    }

    fun setAuthorName(name: String) {
        viewModelScope.launch { accountStore.setAuthorName(name) }
    }

    fun changeAuthorName(name: String) {
        viewModelScope.launch {
            val saved = accountStore.changeAuthorName(name)
            _notice.value = if (saved) {
                "Имя автора обновлено"
            } else {
                "Имя можно менять не чаще 3 раз в неделю"
            }
            if (saved) {
                // Подписываем новые именем всё, что уже опубликовано.
                userCollections.value.filter { it.published }.forEach { publishCollection(it.id) }
            }
        }
    }

    fun refreshFeed() {
        val request = ++feedRequest
        feedJob?.cancel()
        feedJob = viewModelScope.launch {
            _feedLoading.value = true
            try {
                val items = authorApi.feed()
                _feed.value = items
                val now = System.currentTimeMillis()
                feedLoadedAt = now
                feedCache.write(items, now)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Сеть недоступна — остаёмся на сохранённом кэше.
            } finally {
                if (request == feedRequest) _feedLoading.value = false
            }
        }
    }

    /** Обновляем ленту в фоне, только если кэш устарел: раздел открывается сразу. */
    fun refreshFeedIfStale() {
        if (feedJob?.isActive == true) return
        val fresh = _feed.value.isNotEmpty() &&
            System.currentTimeMillis() - feedLoadedAt < FEED_TTL_MS
        if (fresh) return
        refreshFeed()
    }

    /** Просмотр чужой подборки: один раз с устройства, счётчик приходит с сервера. */
    fun markViewed(item: FeedCollection) {
        viewModelScope.launch {
            val device = accountStore.deviceId()
            val count = runCatching { authorApi.view(item.id, device) }.getOrNull() ?: return@launch
            _feed.value = _feed.value.map { if (it.id == item.id) it.copy(views = count) else it }
        }
    }

    /** Реакция на чужую подборку; счётчик обновляется из ответа сервера. */
    fun toggleLike(item: FeedCollection) {
        viewModelScope.launch {
            val device = accountStore.deviceId()
            val liked = item.id in likedIds.value
            val count = runCatching {
                if (liked) authorApi.unlike(item.id, device) else authorApi.like(item.id, device)
            }.getOrNull() ?: return@launch
            accountStore.setLiked(item.id, !liked)
            _feed.value = _feed.value.map { if (it.id == item.id) it.copy(likes = count) else it }
        }
    }

    fun publishCollection(id: String) {
        viewModelScope.launch {
            val collection = collectionsStore.items.first().firstOrNull { it.id == id } ?: return@launch
            // Публикация только для зарегистрированных: код уже есть или привязан Яндекс.
            val code = _syncCode.value
            if (code == null) {
                _notice.value = "Чтобы публиковать, создай код или войди через Яндекс"
                return@launch
            }
            val name = accountStore.readAuthorName().ifBlank { "Автор" }
            try {
                authorApi.publish(
                    key = AuthorApi.authorKey(code),
                    authorName = name,
                    localId = collection.id,
                    title = collection.title,
                    description = collection.description,
                    movieIds = collection.movieIds,
                )
                collectionsStore.setPublished(id, true)
                _notice.value = "Подборка опубликована"
                refreshFeed()
            } catch (error: Exception) {
                _notice.value = "Публикация не удалась: ${error.message?.take(50)}"
            }
        }
    }

    fun unpublishCollection(id: String) {
        viewModelScope.launch {
            val code = ensureSyncCode() ?: return@launch
            try {
                authorApi.unpublish(AuthorApi.authorKey(code), id)
                collectionsStore.setPublished(id, false)
                _notice.value = "Подборка снята с публикации"
                refreshFeed()
            } catch (error: Exception) {
                _notice.value = "Не удалось снять: ${error.message?.take(50)}"
            }
        }
    }

    /** Код синхронизации нужен и для избранного, и как основа личности автора. */
    private suspend fun ensureSyncCode(): String? {
        _syncCode.value?.let { return it }
        val random = SecureRandom()
        val code = buildString { repeat(10) { append(SYNC_ALPHABET[random.nextInt(SYNC_ALPHABET.length)]) } }
        favoritesStore.setCode(code)
        _syncCode.value = code
        _syncStatus.value = SyncStatus.IDLE
        runCatching { syncOnce() }
        return code
    }

    fun createCollection(title: String, movieId: Long? = null) {
        viewModelScope.launch {
            val id = collectionsStore.create(title)
            if (movieId != null) collectionsStore.addMovie(id, movieId)
        }
    }

    fun updateCollection(id: String, title: String, description: String) {
        viewModelScope.launch {
            collectionsStore.update(id, title, description)
            republish(id)
        }
    }

    fun deleteCollection(id: String) {
        viewModelScope.launch {
            val collection = collectionsStore.items.first().firstOrNull { it.id == id }
            if (collection?.published == true) {
                val code = ensureSyncCode()
                if (code != null) runCatching { authorApi.unpublish(AuthorApi.authorKey(code), id) }
            }
            collectionsStore.delete(id)
            refreshFeed()
        }
    }

    fun addToCollection(collectionId: String, movieId: Long) {
        viewModelScope.launch {
            collectionsStore.addMovie(collectionId, movieId)
            signalsStore.record(SignalKind.COLLECTION_ADD, movieId)
            republish(collectionId)
        }
    }

    fun removeFromCollection(collectionId: String, movieId: Long) {
        viewModelScope.launch {
            collectionsStore.removeMovie(collectionId, movieId)
            republish(collectionId)
        }
    }

    fun moveInCollection(collectionId: String, movieId: Long, delta: Int) {
        viewModelScope.launch {
            collectionsStore.moveMovie(collectionId, movieId, delta)
            republish(collectionId)
        }
    }

    /** Правка уже опубликованной подборки сразу уезжает на сервер. */
    private suspend fun republish(collectionId: String) {
        val collection = collectionsStore.items.first().firstOrNull { it.id == collectionId }
        if (collection?.published == true) publishCollection(collectionId)
    }

    private val _syncCode = MutableStateFlow<String?>(null)
    val syncCode: StateFlow<String?> = _syncCode.asStateFlow()

    private val _syncStatus = MutableStateFlow(SyncStatus.OFF)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val syncMutex = Mutex()
    private var syncJob: Job? = null

    private val _filters = MutableStateFlow(FilterState())
    val filters: StateFlow<FilterState> = _filters.asStateFlow()

    val filtered: StateFlow<List<Movie>> =
        combine(repository.state, _filters) { state, filters -> applyFilters(state, filters) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            repository.start()
            // Актёры и люди тяжёлые (18 МБ JSON): разбираем их фоном сразу после
            // первого экрана, чтобы карточка фильма, поиск и страницы людей
            // открывались без задержки и без «хопа» контента.
            launch { repository.ensureCast() }
            launch { repository.ensurePeople() }
        }
        viewModelScope.launch {
            val (cached, savedAt) = feedCache.read()
            if (cached.isNotEmpty() && _feed.value.isEmpty()) {
                _feed.value = cached
                feedLoadedAt = savedAt
            }
            refreshFeedIfStale()
        }
        viewModelScope.launch {
            // Сначала порядок старых избранных, потом синхронизация: иначе обмен
            // отправит нулевые метки и перезапишет только что проставленные.
            favoritesStore.backfillLegacyOrder()
            favoritesStore.backfillWatchedOrder()
            val saved = favoritesStore.code.first()
            _syncCode.value = saved
            _syncStatus.value = if (saved == null) SyncStatus.OFF else SyncStatus.IDLE
            if (saved != null) syncOnce()
        }
    }

    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }

    /** Тяжёлые данные (актёры/люди) прогреваются фоном, здесь — повтор по требованию. */
    fun ensureCast() {
        viewModelScope.launch { repository.ensureCast() }
    }

    fun ensurePeople() {
        viewModelScope.launch { repository.ensurePeople() }
    }

    fun toggleFavorite(id: Long) {
        val added = id !in favorites.value
        Analytics.favorite(id, added)
        viewModelScope.launch {
            favoritesStore.toggle(id)
            signalsStore.record(if (added) SignalKind.FAVORITE_ADD else SignalKind.FAVORITE_REMOVE, id)
            scheduleSync()
        }
    }

    // Отложенное удаление из избранного: на экране «Избранное» фильм остаётся
    // на месте, пока человек не уйдёт с экрана. Иначе одно неверное касание
    // стирает фильм, и непонятно, какой именно.
    private val _pendingFavoriteRemovals = MutableStateFlow<Set<Long>>(emptySet())
    val pendingFavoriteRemovals: StateFlow<Set<Long>> = _pendingFavoriteRemovals.asStateFlow()

    /** Сердечко в избранном: снятое — помечаем, добавленное — сразу в хранилище. */
    fun toggleFavoriteDeferred(id: Long) {
        val pending = _pendingFavoriteRemovals.value
        if (id in pending) {
            _pendingFavoriteRemovals.value = pending - id
            return
        }
        if (id !in favorites.value) {
            toggleFavorite(id)
            return
        }
        _pendingFavoriteRemovals.value = pending + id
    }

    /** Применяет отложенные удаления — вызывается при выходе с экрана избранного. */
    fun flushFavoriteRemovals() {
        val ids = _pendingFavoriteRemovals.value
        if (ids.isEmpty()) return
        _pendingFavoriteRemovals.value = emptySet()
        viewModelScope.launch {
            ids.forEach { favoritesStore.toggle(it) }
            scheduleSync()
        }
    }

    /** Вернуть все снятые сердечки, пока не ушли с экрана. */
    fun cancelFavoriteRemovals() {
        _pendingFavoriteRemovals.value = emptySet()
    }

    fun toggleWatched(id: Long) {
        val wasWatched = id in watched.value
        viewModelScope.launch {
            favoritesStore.toggleWatched(id)
            signalsStore.record(
                if (wasWatched) SignalKind.WATCHED_REMOVE else SignalKind.WATCHED_ADD,
                id,
            )
            scheduleSync()
        }
    }

    /** Открыл карточку фильма — сигнал интереса (и для ленты, и для уведомлений). */
    fun recordMovieView(id: Long) {
        viewModelScope.launch { signalsStore.record(SignalKind.VIEW, id) }
    }

    fun recordTrailerOpen(id: Long) {
        viewModelScope.launch { signalsStore.record(SignalKind.TRAILER, id) }
    }

    fun recordShare(id: Long) {
        viewModelScope.launch { signalsStore.record(SignalKind.SHARE, id) }
    }

    fun recordSimilarOpen(id: Long) {
        viewModelScope.launch { signalsStore.record(SignalKind.SIMILAR, id) }
    }

    /** Подключение к паре по коду с сайта. Возвращает false, если код не подходит. */
    fun connectSync(raw: String): Boolean {
        val code = normalizeSyncCode(raw)
        if (!isValidSyncCode(code)) return false
        viewModelScope.launch {
            favoritesStore.setCode(code)
            _syncCode.value = code
            _syncStatus.value = SyncStatus.IDLE
            syncOnce()
        }
        return true
    }

    /** Новый код пары: текущий список уедет на сервер и появится на другом устройстве. */
    fun createSyncCode(): String {
        val random = SecureRandom()
        val code = buildString {
            repeat(10) { append(SYNC_ALPHABET[random.nextInt(SYNC_ALPHABET.length)]) }
        }
        connectSync(code)
        return code
    }

    fun disconnectSync() {
        syncJob?.cancel()
        viewModelScope.launch {
            favoritesStore.setCode(null)
            _syncCode.value = null
            _syncStatus.value = SyncStatus.OFF
        }
    }

    /** Ручной синк: при открытии списка, возврате в приложение, по кнопке. */
    fun syncNow() {
        if (_syncCode.value == null) return
        viewModelScope.launch { syncOnce() }
    }

    private fun scheduleSync() {
        if (_syncCode.value == null) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            delay(2_500)
            syncOnce()
        }
    }

    private suspend fun syncOnce() {
        val code = _syncCode.value ?: return
        syncMutex.withLock {
            _syncStatus.value = SyncStatus.SYNCING
            try {
                val local = favoritesStore.readMap()
                val remote = syncApi.sync(code, local).optJSONObject("m") ?: JSONObject()
                favoritesStore.applyMap(remote)
                _syncStatus.value = SyncStatus.OK
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _syncStatus.value = SyncStatus.ERROR
            }
        }
    }

    fun setQuery(value: String) {
        _filters.update { it.copy(query = value, actor = null) }
    }

    fun setGenre(id: Int?) {
        _filters.update { it.copy(genre = id, actor = null) }
        trackFilters()
    }

    fun setExcludeGenre(id: Int?) {
        _filters.update { it.copy(excludeGenre = id) }
        trackFilters()
    }

    fun setYears(from: Int?, to: Int?) {
        _filters.update { it.copy(yearFrom = from, yearTo = to) }
        trackFilters()
    }

    fun setRatingMin(value: Int?) {
        _filters.update { it.copy(ratingMin = value) }
        trackFilters()
    }

    fun setReleased(value: Boolean?) {
        _filters.update { it.copy(released = value) }
        trackFilters()
    }

    fun setSort(value: SortType) {
        _filters.update { it.copy(sort = value) }
        trackFilters()
    }

    fun setActor(name: String?) {
        _filters.update { it.copy(actor = name, query = "") }
        trackFilters()
    }

    fun cycleCountry(country: String) {
        _filters.update { current ->
            val include = current.countryInclude.toMutableSet()
            val exclude = current.countryExclude.toMutableSet()
            when {
                country in include -> { include.remove(country); exclude.add(country) }
                country in exclude -> { exclude.remove(country) }
                else -> include.add(country)
            }
            current.copy(countryInclude = include, countryExclude = exclude)
        }
        trackFilters()
    }

    fun clearCountries() {
        _filters.update { it.copy(countryInclude = emptySet(), countryExclude = emptySet()) }
        trackFilters()
    }

    fun resetFilters() {
        _filters.update { FilterState(query = it.query, sort = it.sort) }
        trackFilters()
    }

    fun randomMovie(): Movie? {
        val movie = applyFilters(repository.state.value, _filters.value).randomOrNull()
        Analytics.randomMovie(movie?.id)
        return movie
    }

    private fun trackFilters() {
        val current = _filters.value
        Analytics.filterApply(current.activeFilters, current.sort.name, current.countryCount)
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MainViewModel(
                    container.repository,
                    container.favorites,
                    container.sync,
                    container.userCollections,
                    container.account,
                    container.author,
                    container.viewSettings,
                    container.taste,
                    container.follows,
                    container.forYou,
                    container.feedCache,
                    container.signals,
                )
            }
        }

        private val ruCollator: Collator = Collator.getInstance(Locale("ru", "RU"))

        fun applyFilters(state: CatalogState, filters: FilterState): List<Movie> {
            if (state.movies.isEmpty()) return emptyList()

            val query = filters.query.trim()
            val lower = query.lowercase(Locale.getDefault())

            var actorIds: Set<Long>? = null
            if (!filters.actor.isNullOrBlank()) {
                actorIds = state.personByName(filters.actor)?.movies?.toSet() ?: emptySet()
            } else if (query.isNotEmpty() && state.people.isNotEmpty()) {
                actorIds = state.people.asSequence()
                    .filter { it.name.contains(lower, ignoreCase = true) }
                    .flatMap { it.movies.asSequence() }
                    .toSet()
            }

            val isActorFilter = !filters.actor.isNullOrBlank()

            val result = state.movies.filter { movie ->
                if (isActorFilter && actorIds?.contains(movie.id) != true) return@filter false

                // Дальние премьеры не мешают каталогу: они живут в блоке «Скоро в кино».
                // Исключение — явный поиск по названию: человек ищет конкретный фильм.
                if (query.isEmpty() && filters.released != false && Movie.isFarUpcoming(movie.releaseDate)) return@filter false

                if (filters.excludeGenre != null && movie.genres.contains(filters.excludeGenre)) return@filter false
                if (filters.genre != null && !movie.genres.contains(filters.genre)) return@filter false

                val year = movie.year?.toIntOrNull()
                if (filters.yearFrom != null && (year == null || year < filters.yearFrom)) return@filter false
                if (filters.yearTo != null && (year == null || year > filters.yearTo)) return@filter false
                if (filters.ratingMin != null && (movie.rating ?: 0.0) < filters.ratingMin) return@filter false

                if (filters.released != null) {
                    val upcoming = isUnreleased(movie.releaseDate)
                    if (filters.released == true && upcoming) return@filter false
                    if (filters.released == false && !upcoming) return@filter false
                }

                if (query.isNotEmpty()) {
                    val inTitle = movie.title.contains(lower, ignoreCase = true) ||
                        movie.originalTitle?.contains(lower, ignoreCase = true) == true
                    val inActor = actorIds?.contains(movie.id) == true
                    // Режиссёра ищем тем же полем: «Нолан», «Лунгин», «Гай Ричи».
                    val inDirector = movie.director?.contains(lower, ignoreCase = true) == true
                    if (!inTitle && !inActor && !inDirector) return@filter false
                }

                // Country filter
                if (filters.countryInclude.isNotEmpty()) {
                    val movieCountries = movie.countries ?: emptyList()
                    if (movieCountries.none { countryKey(it) in filters.countryInclude }) return@filter false
                }
                if (filters.countryExclude.isNotEmpty()) {
                    val movieCountries = movie.countries ?: emptyList()
                    if (movieCountries.any { countryKey(it) in filters.countryExclude }) return@filter false
                }

                true
            }

            return when (filters.sort) {
                SortType.POPULARITY -> result.sortedWith(compareByDescending { it.popularity ?: 0.0 })
                SortType.RATING -> result.sortedWith(compareByDescending { it.weightedRating })
                SortType.KP_RATING -> result.sortedWith(compareByDescending { it.kpRating ?: 0.0 })
                SortType.YEAR_DESC -> result.sortedWith(
                    compareByDescending<Movie> { it.releaseKey }.thenByDescending { it.year.orEmpty() },
                )
                SortType.YEAR_ASC -> result.sortedWith(
                    compareBy<Movie> { it.releaseKey }.thenBy { it.year.orEmpty() },
                )
                SortType.TITLE -> result.sortedWith { a, b -> ruCollator.compare(a.title, b.title) }
                SortType.RUNTIME -> result.sortedWith(compareByDescending { it.runtime ?: 0 })
            }
        }
    }
}
