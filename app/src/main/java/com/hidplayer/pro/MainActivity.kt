package com.hidplayer.pro

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hidplayer.pro.data.DeviceActivationManager
import com.hidplayer.pro.data.IptvRepository
import com.hidplayer.pro.model.*
import com.hidplayer.pro.player.TvPlayerEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var activationManager: DeviceActivationManager
    private lateinit var repository: IptvRepository
    private lateinit var playerEngine: TvPlayerEngine
    private val playerStatusText = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        activationManager = DeviceActivationManager(this)
        repository = IptvRepository()
        playerEngine = TvPlayerEngine(this, activationManager.loadPlayerSettings()) { msg ->
            playerStatusText.value = msg
        }

        setContent {
            HidPlayerProV3App(
                activationManager = activationManager,
                repository = repository,
                playerEngine = playerEngine,
                playerStatusText = playerStatusText.value
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        playerEngine.release()
    }
}

@Composable
fun HidPlayerProV3App(
    activationManager: DeviceActivationManager,
    repository: IptvRepository,
    playerEngine: TvPlayerEngine,
    playerStatusText: String
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(activationManager.loadSavedStatus()) }
    var settings by remember { mutableStateOf(activationManager.loadPlayerSettings()) }
    var favorites by remember { mutableStateOf(activationManager.getFavorites()) }
    var screen by remember { mutableStateOf(if (status.isActive) AppScreen.HOME else AppScreen.ACTIVATION) }
    var previousScreen by remember { mutableStateOf(AppScreen.HOME) }

    // Content datasets
    var liveCategories by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var liveChannels by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var movieCategories by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var movies by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var seriesCategories by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var seriesList by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var selectedSeries by remember { mutableStateOf<MediaEntry?>(null) }
    var currentEpisodes by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }

    // PERSISTENT SCROLL & CATEGORY STATES (Never resets to top when pressing Back!)
    var liveSelectedCat by remember { mutableStateOf("ALL") }
    var liveSearch by remember { mutableStateOf("") }
    val liveCatListState = rememberLazyListState()
    val liveChannelListState = rememberLazyListState()

    var movieSelectedCat by remember { mutableStateOf("ALL") }
    var movieSearch by remember { mutableStateOf("") }
    val movieCatListState = rememberLazyListState()
    val movieGridState = rememberLazyGridState()

    var seriesSelectedCat by remember { mutableStateOf("ALL") }
    var seriesSearch by remember { mutableStateOf("") }
    val seriesCatListState = rememberLazyListState()
    val seriesGridState = rememberLazyGridState()

    // Active Player State
    var activePlaylist by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var currentPlayIndex by remember { mutableIntStateOf(0) }
    var currentMediaId by remember { mutableStateOf("") }
    var currentTitle by remember { mutableStateOf("") }
    var isCurrentLive by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }

    fun loadAllContent() {
        scope.launch {
            isLoading = true
            val (lCats, lItems) = repository.loadLive(status, settings.vpnShieldEnabled)
            liveCategories = lCats
            liveChannels = lItems
            val (mCats, mItems) = repository.loadMovies(status, settings.vpnShieldEnabled)
            movieCategories = mCats
            movies = mItems
            val (sCats, sItems) = repository.loadSeries(status, settings.vpnShieldEnabled)
            seriesCategories = sCats
            seriesList = sItems
            isLoading = false
        }
    }

    // Auto-check server activation silently on launch
    LaunchedEffect(Unit) {
        val checked = activationManager.verifyWithServer()
        if (checked.isActive) {
            status = checked
            if (screen == AppScreen.ACTIVATION) screen = AppScreen.HOME
            if (liveChannels.isEmpty()) loadAllContent()
        } else if (status.isActive && liveChannels.isEmpty()) {
            loadAllContent()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0E1B38), Color(0xFF060A15), Color(0xFF03050B)),
                    radius = 1600f
                )
            )
    ) {
        when (screen) {
            AppScreen.ACTIVATION -> ZeroTypingActivationScreen(
                status = status,
                portalUrl = activationManager.getActivationApiUrl(),
                isLoading = isLoading,
                onCheckNow = {
                    scope.launch {
                        isLoading = true
                        status = activationManager.verifyWithServer()
                        isLoading = false
                        if (status.isActive) {
                            screen = AppScreen.HOME
                            loadAllContent()
                        }
                    }
                },
                onManualXtream = { host, user, pass ->
                    activationManager.saveManualXtream(host, user, pass)
                    status = activationManager.loadSavedStatus()
                    screen = AppScreen.HOME
                    loadAllContent()
                },
                onManualM3u = { m3u ->
                    activationManager.saveManualM3u(m3u)
                    status = activationManager.loadSavedStatus()
                    screen = AppScreen.HOME
                    loadAllContent()
                }
            )

            AppScreen.HOME -> CinematicHomeScreen(
                status = status,
                settings = settings,
                liveCount = liveChannels.size,
                movieCount = movies.size,
                seriesCount = seriesList.size,
                isLoading = isLoading,
                onOpenLive = { screen = AppScreen.LIVE_TV },
                onOpenMovies = { screen = AppScreen.MOVIES },
                onOpenSeries = { screen = AppScreen.SERIES },
                onToggleVpn = {
                    val updated = settings.copy(vpnShieldEnabled = !settings.vpnShieldEnabled)
                    settings = updated
                    activationManager.savePlayerSettings(updated)
                    playerEngine.applySettings(updated)
                },
                onOpenSettings = { screen = AppScreen.SETTINGS },
                onRefresh = { loadAllContent() }
            )

            AppScreen.LIVE_TV -> LiveTvSplitScreen(
                categories = liveCategories,
                channels = liveChannels,
                selectedCategory = liveSelectedCat,
                onSelectCategory = { liveSelectedCat = it },
                searchQuery = liveSearch,
                onSearchChange = { liveSearch = it },
                catListState = liveCatListState,
                channelListState = liveChannelListState,
                favorites = favorites,
                onToggleFavorite = { favorites = activationManager.toggleFavorite(it) },
                onPlayChannel = { list, idx ->
                    previousScreen = AppScreen.LIVE_TV
                    activePlaylist = list
                    currentPlayIndex = idx
                    currentMediaId = list[idx].id
                    currentTitle = list[idx].name
                    isCurrentLive = true
                    playerEngine.playStream(list[idx].streamUrl)
                    screen = AppScreen.PLAYER
                },
                onBack = { screen = AppScreen.HOME }
            )

            AppScreen.MOVIES -> PosterGridBrowserScreen(
                title = "الأفلام",
                accent = Color(0xFFFFB300),
                categories = movieCategories,
                items = movies,
                selectedCategory = movieSelectedCat,
                onSelectCategory = { movieSelectedCat = it },
                searchQuery = movieSearch,
                onSearchChange = { movieSearch = it },
                catListState = movieCatListState,
                gridState = movieGridState,
                favorites = favorites,
                onToggleFavorite = { favorites = activationManager.toggleFavorite(it) },
                onSelectItem = { list, idx ->
                    previousScreen = AppScreen.MOVIES
                    activePlaylist = list
                    currentPlayIndex = idx
                    currentMediaId = list[idx].id
                    currentTitle = list[idx].name
                    isCurrentLive = false
                    val resumePos = activationManager.getResumePosition(list[idx].id)
                    playerEngine.playStream(list[idx].streamUrl, resumePos)
                    screen = AppScreen.PLAYER
                },
                onBack = { screen = AppScreen.HOME }
            )

            AppScreen.SERIES -> PosterGridBrowserScreen(
                title = "المسلسلات",
                accent = Color(0xFFC084FC),
                categories = seriesCategories,
                items = seriesList,
                selectedCategory = seriesSelectedCat,
                onSelectCategory = { seriesSelectedCat = it },
                searchQuery = seriesSearch,
                onSearchChange = { seriesSearch = it },
                catListState = seriesCatListState,
                gridState = seriesGridState,
                favorites = favorites,
                onToggleFavorite = { favorites = activationManager.toggleFavorite(it) },
                onSelectItem = { list, idx ->
                    val chosen = list[idx]
                    selectedSeries = chosen
                    scope.launch {
                        isLoading = true
                        currentEpisodes = repository.loadSeriesEpisodes(status, chosen.id, settings.vpnShieldEnabled)
                        isLoading = false
                        screen = AppScreen.SERIES_DETAILS
                    }
                },
                onBack = { screen = AppScreen.HOME }
            )

            AppScreen.SERIES_DETAILS -> SeriesDetailsScreenV3(
                series = selectedSeries,
                episodes = currentEpisodes,
                isLoading = isLoading,
                onPlayEpisode = { ep ->
                    previousScreen = AppScreen.SERIES_DETAILS
                    activePlaylist = currentEpisodes.mapIndexed { i, e ->
                        MediaEntry(e.id, e.title, e.streamUrl, "", e.coverUrl, number = i + 1)
                    }
                    currentPlayIndex = currentEpisodes.indexOf(ep).coerceAtLeast(0)
                    currentMediaId = ep.id
                    currentTitle = ep.title
                    isCurrentLive = false
                    val resumePos = activationManager.getResumePosition(ep.id)
                    playerEngine.playStream(ep.streamUrl, resumePos)
                    screen = AppScreen.PLAYER
                },
                onBack = { screen = AppScreen.SERIES }
            )

            AppScreen.PLAYER -> ProFullscreenPlayerV3(
                playerEngine = playerEngine,
                title = currentTitle,
                statusText = playerStatusText,
                settings = settings,
                onCycleAspectRatio = {
                    val next = (settings.aspectRatioMode + 1) % 3
                    settings = settings.copy(aspectRatioMode = next)
                    activationManager.savePlayerSettings(settings)
                },
                onToggleVpn = {
                    val updated = settings.copy(vpnShieldEnabled = !settings.vpnShieldEnabled)
                    settings = updated
                    activationManager.savePlayerSettings(updated)
                    playerEngine.applySettings(updated)
                },
                onNext = {
                    if (activePlaylist.isNotEmpty()) {
                        if (!isCurrentLive) activationManager.saveResumePosition(currentMediaId, playerEngine.getCurrentPosition())
                        currentPlayIndex = (currentPlayIndex + 1) % activePlaylist.size
                        currentMediaId = activePlaylist[currentPlayIndex].id
                        currentTitle = activePlaylist[currentPlayIndex].name
                        playerEngine.playStream(activePlaylist[currentPlayIndex].streamUrl)
                    }
                },
                onPrev = {
                    if (activePlaylist.isNotEmpty()) {
                        if (!isCurrentLive) activationManager.saveResumePosition(currentMediaId, playerEngine.getCurrentPosition())
                        currentPlayIndex = if (currentPlayIndex - 1 < 0) activePlaylist.lastIndex else currentPlayIndex - 1
                        currentMediaId = activePlaylist[currentPlayIndex].id
                        currentTitle = activePlaylist[currentPlayIndex].name
                        playerEngine.playStream(activePlaylist[currentPlayIndex].streamUrl)
                    }
                },
                onBack = {
                    if (!isCurrentLive) {
                        activationManager.saveResumePosition(currentMediaId, playerEngine.getCurrentPosition())
                    }
                    playerEngine.stop()
                    screen = previousScreen
                }
            )

            AppScreen.SETTINGS -> ProSettingsScreenV3(
                settings = settings,
                deviceId = status.deviceId,
                portalUrl = activationManager.getActivationApiUrl(),
                onUpdateSettings = { updated ->
                    settings = updated
                    activationManager.savePlayerSettings(updated)
                    playerEngine.applySettings(updated)
                },
                onSyncFromPortal = {
                    scope.launch {
                        isLoading = true
                        status = activationManager.verifyWithServer()
                        isLoading = false
                        if (status.isActive) loadAllContent()
                    }
                },
                onOpenActivation = { screen = AppScreen.ACTIVATION },
                onBack = { screen = AppScreen.HOME }
            )
        }
    }
}

@Composable
fun GlassFocusCard(
    modifier: Modifier = Modifier,
    accent: Color = Color(0xFF00E5FF),
    onClick: () -> Unit,
    content: @Composable ColumnScope.(Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "focusScale")

    Column(
        modifier = modifier
            .scale(scale)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (focused) Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.8f)))
                else Brush.linearGradient(listOf(Color(0xFF131F3A), Color(0xFF0C1528)))
            )
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Color.White else accent.copy(alpha = 0.35f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable { onClick() }
            .focusable()
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        content(focused)
    }
}

@Composable
fun CinematicHomeScreen(
    status: ActivationStatus,
    settings: PlayerSettings,
    liveCount: Int,
    movieCount: Int,
    seriesCount: Int,
    isLoading: Boolean,
    onOpenLive: () -> Unit,
    onOpenMovies: () -> Unit,
    onOpenSeries: () -> Unit,
    onToggleVpn: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(36.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Brand Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF00E5FF), Color(0xFF0077FF)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("H", color = Color.Black, fontSize = 36.sp, fontWeight = FontWeight.Black)
                }
                Column {
                    Text("HIDPLAYER PRO", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text("V3.0 CINEMA • ANDROID TV", color = Color(0xFF00E5FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (settings.vpnShieldEnabled) Color(0x3322C55E) else Color(0x33EF4444))
                        .border(1.dp, if (settings.vpnShieldEnabled) Color(0xFF22C55E) else Color(0xFFEF4444), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (settings.vpnShieldEnabled) "VPN SHIELD: ON" else "VPN SHIELD: OFF",
                        color = if (settings.vpnShieldEnabled) Color(0xFF4ADE80) else Color(0xFFFCA5A5),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("ID: ${status.deviceId}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("الصلاحية: ${status.expiryDate}", color = Color(0xFF4ADE80), fontSize = 13.sp)
                }
            }
        }

        // Main 3 Hero Tiles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            HeroTile(
                icon = Icons.Default.LiveTv,
                title = "البث المباشر",
                subtitle = if (isLoading) "جاري التحديث..." else "$liveCount قناة",
                accent = Color(0xFF00E5FF),
                modifier = Modifier.weight(1f).height(200.dp),
                onClick = onOpenLive
            )
            HeroTile(
                icon = Icons.Default.Movie,
                title = "الأفلام",
                subtitle = if (isLoading) "جاري التحديث..." else "$movieCount فيلم",
                accent = Color(0xFFFFB300),
                modifier = Modifier.weight(1f).height(200.dp),
                onClick = onOpenMovies
            )
            HeroTile(
                icon = Icons.Default.Tv,
                title = "المسلسلات",
                subtitle = if (isLoading) "جاري التحديث..." else "$seriesCount مسلسل",
                accent = Color(0xFFC084FC),
                modifier = Modifier.weight(1f).height(200.dp),
                onClick = onOpenSeries
            )
        }

        // Bottom Dock
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            SmallDockTile(
                icon = Icons.Default.Security,
                title = if (settings.vpnShieldEnabled) "درع VPN: مفعل ✓" else "تفعيل درع VPN",
                accent = if (settings.vpnShieldEnabled) Color(0xFF22C55E) else Color(0xFFEF4444),
                modifier = Modifier.weight(1f).height(76.dp),
                onClick = onToggleVpn
            )
            SmallDockTile(
                icon = Icons.Default.Settings,
                title = "إعدادات المشغل والثبات",
                accent = Color(0xFF38BDF8),
                modifier = Modifier.weight(1f).height(76.dp),
                onClick = onOpenSettings
            )
            SmallDockTile(
                icon = Icons.Default.Refresh,
                title = "تحديث السيرفر والمحتوى",
                accent = Color(0xFF10B981),
                modifier = Modifier.weight(1f).height(76.dp),
                onClick = onRefresh
            )
        }
    }
}

@Composable
fun HeroTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    GlassFocusCard(modifier = modifier, accent = accent, onClick = onClick) { focused ->
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (focused) Color.Black else accent,
            modifier = Modifier.size(54.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            color = if (focused) Color.Black else Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            color = if (focused) Color(0xFF111827) else Color(0xFF94A3B8),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun SmallDockTile(
    icon: ImageVector,
    title: String,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    GlassFocusCard(modifier = modifier, accent = accent, onClick = onClick) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = title, tint = if (focused) Color.Black else accent, modifier = Modifier.size(26.dp))
            Text(title, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun LiveTvSplitScreen(
    categories: List<CategoryItem>,
    channels: List<MediaEntry>,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    catListState: LazyListState,
    channelListState: LazyListState,
    favorites: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onPlayChannel: (List<MediaEntry>, Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val filtered = remember(channels, selectedCategory, searchQuery, favorites) {
        channels.filter { item ->
            val matchCat = when (selectedCategory) {
                "ALL" -> true
                "FAV" -> favorites.contains(item.id)
                else -> item.categoryId == selectedCategory
            }
            val matchSearch = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
            matchCat && matchSearch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp)
            .onPreviewKeyEvent {
                if (it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK && it.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    onBack(); true
                } else false
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("البث المباشر (${filtered.size})", color = Color(0xFF00E5FF), fontSize = 24.sp, fontWeight = FontWeight.Black)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("بحث عن قناة...") },
                singleLine = true,
                modifier = Modifier.width(300.dp)
            )
            GlassFocusCard(modifier = Modifier.width(120.dp).height(52.dp), onClick = onBack) { focused ->
                Text("رجوع", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }

        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LazyColumn(
                state = catListState,
                modifier = Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0B1324))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(categories, key = { _, c -> c.id }) { _, cat ->
                    GlassFocusCard(
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        accent = if (cat.id == selectedCategory) Color(0xFF00E5FF) else Color(0xFF334155),
                        onClick = { onSelectCategory(cat.id) }
                    ) { focused ->
                        Text(
                            text = cat.name,
                            color = if (focused) Color.Black else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            LazyColumn(
                state = channelListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0B1324))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(filtered, key = { _, ch -> ch.id }) { idx, ch ->
                    val isFav = favorites.contains(ch.id)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassFocusCard(
                            modifier = Modifier.weight(1f).height(64.dp),
                            accent = Color(0xFF00E5FF),
                            onClick = { onPlayChannel(filtered, idx) }
                        ) { focused ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (ch.logoUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(ch.logoUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = ch.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                                    )
                                }
                                Text(
                                    text = "${ch.number}. ${ch.name}",
                                    color = if (focused) Color.Black else Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        GlassFocusCard(
                            modifier = Modifier.size(64.dp),
                            accent = if (isFav) Color(0xFFFFD700) else Color(0xFF334155),
                            onClick = { onToggleFavorite(ch.id) }
                        ) { focused ->
                            Icon(
                                imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = "Fav",
                                tint = if (focused) Color.Black else if (isFav) Color(0xFFFFD700) else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PosterGridBrowserScreen(
    title: String,
    accent: Color,
    categories: List<CategoryItem>,
    items: List<MediaEntry>,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    catListState: LazyListState,
    gridState: LazyGridState,
    favorites: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onSelectItem: (List<MediaEntry>, Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val filtered = remember(items, selectedCategory, searchQuery, favorites) {
        items.filter { item ->
            val matchCat = when (selectedCategory) {
                "ALL" -> true
                "FAV" -> favorites.contains(item.id)
                else -> item.categoryId == selectedCategory
            }
            val matchSearch = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
            matchCat && matchSearch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp)
            .onPreviewKeyEvent {
                if (it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK && it.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    onBack(); true
                } else false
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$title (${filtered.size})", color = accent, fontSize = 24.sp, fontWeight = FontWeight.Black)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("بحث بالاسم...") },
                singleLine = true,
                modifier = Modifier.width(300.dp)
            )
            GlassFocusCard(modifier = Modifier.width(120.dp).height(52.dp), accent = accent, onClick = onBack) { focused ->
                Text("رجوع", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }

        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Left Categories Sidebar
            LazyColumn(
                state = catListState,
                modifier = Modifier
                    .width(240.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0B1324))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(categories, key = { _, c -> c.id }) { _, cat ->
                    GlassFocusCard(
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        accent = if (cat.id == selectedCategory) accent else Color(0xFF334155),
                        onClick = { onSelectCategory(cat.id) }
                    ) { focused ->
                        Text(
                            text = cat.name,
                            color = if (focused) Color.Black else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Right Cinematic Poster Grid (Netflix Style)
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                state = gridState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF080E1C))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(filtered, key = { _, item -> item.id }) { idx, item ->
                    PosterCard(
                        item = item,
                        accent = accent,
                        isFav = favorites.contains(item.id),
                        onClick = { onSelectItem(filtered, idx) },
                        context = context
                    )
                }
            }
        }
    }
}

@Composable
fun PosterCard(
    item: MediaEntry,
    accent: Color,
    isFav: Boolean,
    onClick: () -> Unit,
    context: android.content.Context
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, label = "posterScale")

    Box(
        modifier = Modifier
            .scale(scale)
            .aspectRatio(0.68f)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF142038))
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Color.White else accent.copy(alpha = 0.25f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .focusable()
    ) {
        if (item.logoUrl.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.logoUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A)))),
                contentAlignment = Alignment.Center
            ) {
                Text("H", color = accent.copy(alpha = 0.35f), fontSize = 44.sp, fontWeight = FontWeight.Black)
            }
        }

        // Top Rating Badge
        if (item.rating.isNotBlank() && item.rating != "0") {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("★ ${item.rating}", color = Color(0xFFFFD700), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (isFav) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(0xCC000000)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFFD700), modifier = Modifier.size(14.dp))
            }
        }

        // Bottom Title Gradient Overlay
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE000000))))
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Text(
                text = item.name,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SeriesDetailsScreenV3(
    series: MediaEntry?,
    episodes: List<EpisodeItem>,
    isLoading: Boolean,
    onPlayEpisode: (EpisodeItem) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp)
            .onPreviewKeyEvent {
                if (it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK && it.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    onBack(); true
                } else false
            },
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Left Series Cover Poster
        Column(
            modifier = Modifier.width(260.dp).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF142038))
                    .border(2.dp, Color(0xFFC084FC), RoundedCornerShape(16.dp))
            ) {
                if (!series?.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(series?.logoUrl).crossfade(true).build(),
                        contentDescription = series?.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Text(series?.name ?: "", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 2)
            GlassFocusCard(modifier = Modifier.fillMaxWidth().height(54.dp), accent = Color(0xFFC084FC), onClick = onBack) { focused ->
                Text("رجوع للمسلسلات", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }

        // Right Episodes List
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Text("الحلقات (${episodes.size})", color = Color(0xFFC084FC), fontSize = 24.sp, fontWeight = FontWeight.Black)
            Spacer(modifier = Modifier.height(12.dp))
            if (isLoading) {
                Text("جاري تحميل الحلقات...", color = Color.White, fontSize = 18.sp)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(episodes, key = { _, ep -> ep.id }) { _, ep ->
                        GlassFocusCard(
                            modifier = Modifier.fillMaxWidth().height(64.dp),
                            accent = Color(0xFFC084FC),
                            onClick = { onPlayEpisode(ep) }
                        ) { focused ->
                            Text(
                                text = ep.title,
                                color = if (focused) Color.Black else Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProFullscreenPlayerV3(
    playerEngine: TvPlayerEngine,
    title: String,
    statusText: String,
    settings: PlayerSettings,
    onCycleAspectRatio: () -> Unit,
    onToggleVpn: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onBack: () -> Unit
) {
    var audioToast by remember { mutableStateOf("") }
    var showHud by remember { mutableStateOf(true) }

    LaunchedEffect(showHud, title) {
        if (showHud) {
            delay(5000)
            showHud = false
        }
    }

    val resizeMode = when (settings.aspectRatioMode) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val ratioLabel = when (settings.aspectRatioMode) {
        1 -> "ملء الشاشة"
        2 -> "تكبير"
        else -> "أصلي"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    showHud = true
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { onNext(); true }
                        KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { onPrev(); true }
                        KeyEvent.KEYCODE_BACK -> { onBack(); true }
                        else -> false
                    }
                } else false
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = playerEngine.exoPlayer
                    useController = true
                    controllerAutoShow = true
                    this.resizeMode = resizeMode
                }
            },
            update = { view ->
                view.player = playerEngine.exoPlayer
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        if (showHud) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xDD000000), Color.Transparent)))
                    .padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassFocusCard(modifier = Modifier.height(48.dp), accent = Color(0xFF00E5FF), onClick = onCycleAspectRatio) { focused ->
                        Text("الشاشة: $ratioLabel", color = if (focused) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    GlassFocusCard(
                        modifier = Modifier.height(48.dp),
                        accent = Color(0xFFFFB300),
                        onClick = { audioToast = playerEngine.cycleAudioTrack() }
                    ) { focused ->
                        Text("الصوت", color = if (focused) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    GlassFocusCard(
                        modifier = Modifier.height(48.dp),
                        accent = if (settings.vpnShieldEnabled) Color(0xFF22C55E) else Color(0xFFEF4444),
                        onClick = onToggleVpn
                    ) { focused ->
                        Text(if (settings.vpnShieldEnabled) "VPN ✓" else "VPN ✕", color = if (focused) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (statusText.isNotBlank() || audioToast.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(
                    text = statusText.ifBlank { audioToast },
                    color = Color(0xFF00E5FF),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun ProSettingsScreenV3(
    settings: PlayerSettings,
    deviceId: String,
    portalUrl: String,
    onUpdateSettings: (PlayerSettings) -> Unit,
    onSyncFromPortal: () -> Unit,
    onOpenActivation: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(30.dp)
            .onPreviewKeyEvent {
                if (it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK && it.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    onBack(); true
                } else false
            },
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("إعدادات المشغل الاحترافي (V3.0)", color = Color(0xFF00E5FF), fontSize = 26.sp, fontWeight = FontWeight.Black)
                Text("Device ID: $deviceId • البوابة: $portalUrl", color = Color(0xFF94A3B8), fontSize = 13.sp)
            }
            GlassFocusCard(modifier = Modifier.width(120.dp).height(52.dp), onClick = onBack) { focused ->
                Text("رجوع", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }

        Text("1. التخزين المؤقت (Buffer Profile):", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("FAST" to "سريع (Fast)", "BALANCED" to "متوازن", "ANTI_FREEZE" to "ضد التقطيع (45s)").forEach { (key, label) ->
                GlassFocusCard(
                    modifier = Modifier.weight(1f).height(64.dp),
                    accent = if (settings.bufferMode == key) Color(0xFF22C55E) else Color(0xFF334155),
                    onClick = { onUpdateSettings(settings.copy(bufferMode = key)) }
                ) { focused ->
                    Text(label, color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        Text("2. هوية المشغل (User-Agent لتجاوز الحجب) و Decoder:", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("HIDPLAYER", "VLC", "SMARTERS", "CHROME").forEach { ua ->
                GlassFocusCard(
                    modifier = Modifier.weight(1f).height(58.dp),
                    accent = if (settings.userAgentMode == ua) Color(0xFF00E5FF) else Color(0xFF334155),
                    onClick = { onUpdateSettings(settings.copy(userAgentMode = ua)) }
                ) { focused ->
                    Text(ua, color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassFocusCard(
                modifier = Modifier.weight(1f).height(64.dp),
                accent = if (settings.decoderMode == "HARDWARE") Color(0xFF00E5FF) else Color(0xFF334155),
                onClick = { onUpdateSettings(settings.copy(decoderMode = "HARDWARE")) }
            ) { focused ->
                Text("Hardware Decoder", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
            GlassFocusCard(
                modifier = Modifier.weight(1f).height(64.dp),
                accent = if (settings.decoderMode == "SOFTWARE") Color(0xFF00E5FF) else Color(0xFF334155),
                onClick = { onUpdateSettings(settings.copy(decoderMode = "SOFTWARE")) }
            ) { focused ->
                Text("Software Decoder", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
            GlassFocusCard(
                modifier = Modifier.weight(1f).height(64.dp),
                accent = if (settings.vpnShieldEnabled) Color(0xFF22C55E) else Color(0xFFEF4444),
                onClick = { onUpdateSettings(settings.copy(vpnShieldEnabled = !settings.vpnShieldEnabled)) }
            ) { focused ->
                Text(if (settings.vpnShieldEnabled) "VPN Shield: ON ✓" else "VPN Shield: OFF", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassFocusCard(modifier = Modifier.weight(1f).height(64.dp), accent = Color(0xFF10B981), onClick = onSyncFromPortal) { focused ->
                Text("مزامنة السيرفر من موقعك تلقائياً", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
            GlassFocusCard(modifier = Modifier.weight(1f).height(64.dp), accent = Color(0xFFFFB300), onClick = onOpenActivation) { focused ->
                Text("شاشة التفعيل / الإدخال اليدوي", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun ZeroTypingActivationScreen(
    status: ActivationStatus,
    portalUrl: String,
    isLoading: Boolean,
    onCheckNow: () -> Unit,
    onManualXtream: (String, String, String) -> Unit,
    onManualM3u: (String) -> Unit
) {
    var showManual by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(status.host) }
    var user by remember { mutableStateOf(status.username) }
    var pass by remember { mutableStateOf(status.password) }
    var m3u by remember { mutableStateOf(status.m3uUrl) }

    // Auto-poll portal every 8 seconds while waiting on activation screen
    LaunchedEffect(showManual) {
        if (!showManual) {
            while (true) {
                delay(8000)
                onCheckNow()
            }
        }
    }

    if (!showManual) {
        Box(modifier = Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .width(720.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0E172C))
                    .border(2.dp, Color(0xFF00E5FF), RoundedCornerShape(24.dp))
                    .padding(36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("HIDPLAYER PRO", color = Color(0xFF00E5FF), fontSize = 32.sp, fontWeight = FontWeight.Black)
                Text("فعّل جهازك عن بُعد من موقعك بدون كتابة أي شيء بالريموت:", color = Color(0xFFCBD5E1), fontSize = 16.sp)

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF060B18))
                        .border(2.dp, Color(0xFFFFD700), RoundedCornerShape(14.dp))
                        .padding(horizontal = 36.dp, vertical = 14.dp)
                ) {
                    Text(status.deviceId, color = Color(0xFFFFD700), fontSize = 44.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                }

                Text("بوابة التفعيل: $portalUrl", color = Color(0xFF38BDF8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (status.message.isNotBlank()) {
                    Text(status.message, color = Color(0xFFFACC15), fontSize = 14.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassFocusCard(modifier = Modifier.weight(1f).height(62.dp), accent = Color(0xFF22C55E), onClick = onCheckNow) { focused ->
                        Text(if (isLoading) "جاري الفحص..." else "تحقق من التفعيل الآن", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Black)
                    }
                    GlassFocusCard(modifier = Modifier.weight(1f).height(62.dp), accent = Color(0xFF64748B), onClick = { showManual = true }) { focused ->
                        Text("إدخال يدوي (احتياطي)", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().padding(36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("إدخال سيرفر مباشر (Xtream / M3U)", color = Color(0xFF00E5FF), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                GlassFocusCard(modifier = Modifier.width(160.dp).height(48.dp), onClick = { showManual = false }) { focused ->
                    Text("العودة للتفعيل التلقائي", color = if (focused) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host (http://domain:port)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            GlassFocusCard(modifier = Modifier.fillMaxWidth().height(54.dp), accent = Color(0xFF00E5FF), onClick = { if (host.isNotBlank()) onManualXtream(host, user, pass) }) { focused ->
                Text("حفظ وتشغيل Xtream", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(value = m3u, onValueChange = { m3u = it }, label = { Text("رابط M3U مباشر") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            GlassFocusCard(modifier = Modifier.fillMaxWidth().height(54.dp), accent = Color(0xFF22C55E), onClick = { if (m3u.isNotBlank()) onManualM3u(m3u) }) { focused ->
                Text("حفظ وتشغيل M3U", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}
