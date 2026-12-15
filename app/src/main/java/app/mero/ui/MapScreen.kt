package app.mero.ui

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.location.Location
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.mero.R
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val MoscowFallback = GeoPoint(55.7522, 37.6156)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    events: List<Event>,
    location: UserLocation?,
    locationEnabled: Boolean,
    onSelect: (Event) -> Unit,
    onLocationChange: (Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as FragmentActivity
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategoriesCsv by rememberSaveable { mutableStateOf("") }
    val selectedCategories = selectedCategoriesCsv.split('|').filter { it.isNotBlank() }.toSet()
    var selectedDate by rememberSaveable { mutableStateOf("Все") }
    var distanceEnabled by rememberSaveable { mutableStateOf(false) }
    var distanceKm by rememberSaveable { mutableStateOf(5f) }
    var freeOnly by rememberSaveable { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var cameraLat by rememberSaveable { mutableStateOf(MoscowFallback.latitude) }
    var cameraLng by rememberSaveable { mutableStateOf(MoscowFallback.longitude) }
    var cameraZoom by rememberSaveable { mutableStateOf(13.0) }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var followLocation by rememberSaveable { mutableStateOf(true) }
    var nearbyExpanded by rememberSaveable { mutableStateOf(false) }
    var locationWarningVisible by rememberSaveable { mutableStateOf(true) }
    var bottomPanelHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var displayedLocation by remember { mutableStateOf(MoscowFallback) }
    var locationAvailable by remember { mutableStateOf<Boolean?>(null) }
    var online by remember { mutableStateOf(true) }
    var useOsmFallback by remember { mutableStateOf(false) }
    val categories = remember(events) { events.map { it.tag }.distinct().sorted() }
    val filtered = events.filter { event ->
        (query.isBlank() || listOf(event.title, event.city, event.tag, event.address.orEmpty()).any {
            it.contains(query.trim(), ignoreCase = true)
        }) &&
            (selectedCategories.isEmpty() || event.tag in selectedCategories) &&
            (!freeOnly || event.isFree) &&
            matchesDateFilter(event, selectedDate) &&
            (!distanceEnabled || (location != null &&
                distanceMeters(location.lat, location.lng, event.lat, event.lng) <= distanceKm * 1000))
    }

    LaunchedEffect(location == null) {
        if (location == null) distanceEnabled = false
    }

    val locationController = remember {
        MapLocationController(
            context = context,
            onLocation = { point ->
                displayedLocation = point
                locationAvailable = true
                onLocationChange(point.latitude, point.longitude)
                if (followLocation) mapView?.controller?.animateTo(point)
            },
            onUnavailable = { locationAvailable = false },
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (locationEnabled && result.values.any { it }) locationController.start() else locationAvailable = false
    }
    LaunchedEffect(locationEnabled) {
        if (!locationEnabled) {
            locationController.stop()
            displayedLocation = MoscowFallback
            locationAvailable = false
            return@LaunchedEffect
        }
        val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (permissions.any { ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            locationController.start()
        } else {
            permissionLauncher.launch(permissions)
        }
    }
    DisposableEffect(Unit) { onDispose { locationController.stop() } }
    DisposableEffect(lifecycleOwner, locationEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    mapView?.onResume()
                    (mapView?.tag as? MarkerRenderState)?.let {
                        it.paused = false
                        mapView?.let { map -> it.syncAnimations(map) }
                    }
                    if (locationEnabled) locationController.start()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    mapView?.let { map ->
                        val renderState = map.tag as? MarkerRenderState
                        if (renderState != null) {
                            cameraLat = renderState.cameraLat
                            cameraLng = renderState.cameraLng
                            cameraZoom = map.zoomLevelDouble
                            renderState.paused = true
                            renderState.syncAnimations(map)
                        }
                        map.onPause()
                    }
                    locationController.stop()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            locationController.stop()
        }
    }
    LaunchedEffect(Unit) {
        useOsmFallback = withContext(Dispatchers.IO) { cartoRequiresApiKey() }
    }
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        online = manager.activeNetwork?.let { manager.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } == true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = manager.activeNetwork != null }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().statusBarsPadding().clipToBounds().background(MeroColors.Background),
    ) {
        val compactHeight = maxHeight < 500.dp
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val cacheRoot = File(viewContext.noBackupFilesDir, "osmdroid").apply { mkdirs() }
                Configuration.getInstance().apply {
                    userAgentValue = "Mero/1.0"
                    osmdroidBasePath = cacheRoot
                    osmdroidTileCache = File(cacheRoot, "tiles").apply { mkdirs() }
                }
                MapView(viewContext).apply {
                    setTileSource(CartoDarkTileSource)
                    setBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
                    overlayManager.tilesOverlay.setLoadingBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
                    overlayManager.tilesOverlay.setLoadingLineColor(android.graphics.Color.rgb(17, 17, 17))
                    setMultiTouchControls(true)
                    controller.setZoom(cameraZoom)
                    controller.setCenter(GeoPoint(cameraLat, cameraLng))
                    tag = MarkerRenderState().apply { tileSourceName = "carto" }
                    setOnTouchListener { view, motionEvent ->
                        val currentMap = view as MapView
                        val state = currentMap.tag as MarkerRenderState
                        when (motionEvent.action) {
                            MotionEvent.ACTION_DOWN -> {
                                state.interacting = true
                                state.syncAnimations(currentMap)
                            }
                            MotionEvent.ACTION_MOVE -> followLocation = false
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                currentMap.postDelayed({
                                    state.interacting = false
                                    state.syncAnimations(currentMap)
                                }, 300L)
                            }
                        }
                        false
                    }
                    installMapListeners(this) { cameraZoom = it }
                }
            },
            update = { map ->
                mapView = map
                val renderState = map.tag as MarkerRenderState
                renderState.updateInput(
                    filtered,
                    displayedLocation,
                    locationAvailable == true,
                    onSelect,
                    { group -> EventListBottomSheetDialogFragment.show(activity, group.map { it.id }) },
                )
                val sourceName = if (useOsmFallback) "osm" else "carto"
                if (renderState.tileSourceName != sourceName) {
                    map.setTileSource(if (useOsmFallback) TileSourceFactory.MAPNIK else CartoDarkTileSource)
                    renderState.tileSourceName = sourceName
                }
                map.overlayManager.tilesOverlay.setColorFilter(if (useOsmFallback) DarkOsmColorFilter else null)
                val loadingColor = if (useOsmFallback) 230 else 17
                map.overlayManager.tilesOverlay.setLoadingBackgroundColor(
                    android.graphics.Color.rgb(loadingColor, loadingColor, loadingColor),
                )
                map.overlayManager.tilesOverlay.setLoadingLineColor(
                    android.graphics.Color.rgb(loadingColor, loadingColor, loadingColor),
                )
                if (renderState.needsRebuild(filtered, displayedLocation, locationAvailable == true)) {
                    rebuildMarkers(map, filtered, displayedLocation, locationAvailable == true, onSelect, renderState.onGroup)
                }
            },
            onRelease = { map ->
                (map.tag as? MarkerRenderState)?.let {
                    it.detached = true
                    it.stop()
                }
                map.onDetach()
            },
        )

        Column(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.86f)).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = { showFilters = true },
                    modifier = Modifier.background(MeroColors.Surface.copy(alpha = 0.82f), RoundedCornerShape(12.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                ) {
                    Icon(painterResource(R.drawable.ic_filter), "Фильтры и поиск", tint = MeroColors.Event, modifier = Modifier.size(24.dp))
                }
            }
            if (locationAvailable == false && locationWarningVisible) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().background(MeroColors.Surface, RoundedCornerShape(8.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Геолокация недоступна — расстояния скрыты",
                        style = MeroType.Caption,
                        color = MeroColors.Text,
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                    )
                    IconButton(onClick = { locationWarningVisible = false }) {
                        Icon(painterResource(R.drawable.ic_close), "Скрыть предупреждение", tint = MeroColors.SecondaryText)
                    }
                }
            }
        }

        IconButton(
            onClick = {
                followLocation = true
                mapView?.controller?.animateTo(displayedLocation)
            },
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = with(density) { bottomPanelHeight.toDp() } + 16.dp)
                .background(MeroColors.Surface.copy(alpha = 0.82f), RoundedCornerShape(12.dp))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
        ) {
            Icon(
                painterResource(R.drawable.ic_location),
                "Моя локация",
                tint = if (followLocation && locationAvailable == true) MeroColors.Navigation else MeroColors.SecondaryText,
            )
        }

        if (!online) {
            Column(
                Modifier.align(Alignment.Center).padding(16.dp).widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .background(MeroColors.Surface, RoundedCornerShape(8.dp)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Нет сети. Доступны только сохранённые тайлы.", style = MeroType.Body, color = MeroColors.Text)
                Spacer(Modifier.height(12.dp))
                MeroPrimaryButton("Повторить", { mapView?.onResume() })
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { bottomPanelHeight = it.height }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable {
                    if (compactHeight) {
                        EventListBottomSheetDialogFragment.show(activity, filtered.map { it.id })
                    } else {
                        nearbyExpanded = !nearbyExpanded
                    }
                }
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MeroColors.Surface.copy(alpha = 0.84f),
                            MeroColors.Background.copy(alpha = 0.68f),
                        ),
                    ),
                    RoundedCornerShape(18.dp),
                )
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp)),
        ) {
            if (compactHeight) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Событий: ${filtered.size}",
                        style = MeroType.PanelTitle,
                        color = MeroColors.Text,
                        modifier = Modifier.weight(1f),
                    )
                    Text("Открыть список", style = MeroType.Button, color = MeroColors.Navigation)
                }
            } else {
                Box(Modifier.padding(top = 8.dp).size(34.dp, 3.dp).align(Alignment.CenterHorizontally)
                    .background(MeroColors.Divider, RoundedCornerShape(2.dp)))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Рядом с вами · ${filtered.size}",
                        style = MeroType.PanelTitle,
                        color = MeroColors.Text,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (nearbyExpanded) "Скрыть" else "Показать",
                        style = MeroType.Button,
                        color = MeroColors.Navigation,
                    )
                }
            }
            if (!compactHeight && nearbyExpanded && filtered.isEmpty()) {
                Text(
                    "События не найдены. Измените поиск или фильтры.",
                    style = MeroType.Meta,
                    color = MeroColors.SecondaryText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else if (!compactHeight && nearbyExpanded) {
                filtered.take(2).forEachIndexed { index, event ->
                    EventRow(event, { onSelect(event) }, location = location)
                    if (index == 0 && filtered.size > 1) MeroDividerLine()
                }
                if (filtered.size > 2) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MeroTextButton("Все события: ${filtered.size}", {
                            EventListBottomSheetDialogFragment.show(activity, filtered.map { it.id })
                        })
                    }
                }
            }
        }
    }

    if (showFilters) {
        ModalBottomSheet(onDismissRequest = { showFilters = false }, containerColor = MeroColors.Surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text("Фильтры", style = MeroType.PanelTitle, color = MeroColors.Text)
                Spacer(Modifier.height(16.dp))
                MeroTextField(query, { query = it }, "Поиск событий", Modifier.fillMaxWidth(), R.drawable.ic_search)
                Spacer(Modifier.height(16.dp))
                Text("Категории", style = MeroType.ListTitle, color = MeroColors.Text)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MeroChip("Все", selectedCategories.isEmpty(), { selectedCategoriesCsv = "" })
                    categories.forEach { category ->
                        MeroChip(category, category in selectedCategories, {
                            selectedCategoriesCsv = selectedCategories.toMutableSet().apply {
                                if (category in this) remove(category) else add(category)
                            }.joinToString("|")
                        })
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Дата", style = MeroType.ListTitle, color = MeroColors.Text)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Все", "Сегодня", "Завтра", "Выходные").forEach { date ->
                        MeroChip(date, selectedDate == date, { selectedDate = date }, selectedColor = MeroColors.Navigation)
                    }
                }
                Spacer(Modifier.height(16.dp))
                SettingSwitchRow(
                    title = "Ограничить по расстоянию",
                    subtitle = if (location == null) "Нужна геолокация" else "Радиус: до ${distanceKm.toInt()} км",
                    checked = distanceEnabled,
                    onCheckedChange = { distanceEnabled = it },
                    enabled = location != null,
                )
                if (distanceEnabled && location != null) {
                    Slider(
                        value = distanceKm,
                        onValueChange = { distanceKm = it },
                        valueRange = 1f..20f,
                        colors = SliderDefaults.colors(
                            thumbColor = MeroColors.Event,
                            activeTrackColor = MeroColors.Event,
                            inactiveTrackColor = MeroColors.Divider,
                        ),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Только бесплатные", style = MeroType.ListTitle, color = MeroColors.Text, modifier = Modifier.weight(1f))
                    MeroChip("0 ₽", freeOnly, { freeOnly = !freeOnly }, selectedColor = MeroColors.Navigation)
                }
                Spacer(Modifier.height(24.dp))
                MeroPrimaryButton("Показать события: ${filtered.size}", { showFilters = false }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                MeroTextButton("Сбросить", {
                    selectedCategoriesCsv = ""
                    selectedDate = "Все"
                    distanceEnabled = false
                    distanceKm = 5f
                    freeOnly = false
                    query = ""
                }, MeroColors.SecondaryText)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

internal fun matchesDateFilter(event: Event, filter: String, today: LocalDate = LocalDate.now()): Boolean {
    if (filter == "Все") return true
    val date = runCatching {
        Instant.parse(event.startAt).atZone(ZoneId.systemDefault()).toLocalDate()
    }.getOrNull() ?: return false
    return when (filter) {
        "Сегодня" -> date == today
        "Завтра" -> date == today.plusDays(1)
        "Выходные" -> {
            val saturday = when (today.dayOfWeek) {
                DayOfWeek.SATURDAY -> today
                DayOfWeek.SUNDAY -> today.minusDays(1)
                else -> today.plusDays((DayOfWeek.SATURDAY.value - today.dayOfWeek.value).toLong())
            }
            date == saturday || date == saturday.plusDays(1)
        }
        else -> true
    }
}

private object CartoDarkTileSource : OnlineTileSourceBase(
    "CartoDB Dark",
    0,
    19,
    256,
    ".png",
    arrayOf("https://basemaps.cartocdn.com/dark_all/"),
) {
    override fun getTileURLString(tileIndex: Long): String =
        baseUrl + MapTileIndex.getZoom(tileIndex) + "/" + MapTileIndex.getX(tileIndex) + "/" + MapTileIndex.getY(tileIndex) + mImageFilenameEnding
}

private val DarkOsmColorFilter = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            -0.15975f, -0.50325f, -0.054f, 0f, 190f,
            -0.15975f, -0.50325f, -0.054f, 0f, 190f,
            -0.15975f, -0.50325f, -0.054f, 0f, 190f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private fun cartoRequiresApiKey(): Boolean {
    val connection = runCatching {
        URL("https://basemaps.cartocdn.com/dark_all/13/4950/2560.png").openConnection() as HttpURLConnection
    }.getOrElse { return false }
    return try {
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.setRequestProperty("User-Agent", "Mero/1.0")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return false
        val digest = MessageDigest.getInstance("SHA-256").digest(connection.inputStream.readBytes())
        digest.toHexString() == "cc3f31364a735d9a8179af36b3db7617cdff8bdb0248654ebcc3df91607abedc"
    } catch (_: Exception) {
        false
    } finally {
        connection.disconnect()
    }
}

private fun ByteArray.toHexString() = joinToString("") { "%02x".format(it) }

private class MarkerRenderState {
    var selectedEventId: String? = null
    var detached = false
    var paused = false
    var interacting = false
    var lastEvents: List<Event>? = null
    var lastLocation: GeoPoint? = null
    var lastLocationAvailable: Boolean? = null
    var lastZoom = Double.NaN
    var tileSourceName: String? = null
    var cameraLat = MoscowFallback.latitude
    var cameraLng = MoscowFallback.longitude
    var currentEvents: List<Event> = emptyList()
    var currentLocation: GeoPoint = MoscowFallback
    var currentLocationAvailable = false
    var onSelect: (Event) -> Unit = {}
    var onGroup: (List<Event>) -> Unit = {}
    val drawables = mutableListOf<MapMarkerDrawable>()
    var animationProgress = 0f
        private set
    private var animator: ValueAnimator? = null
    private var lastAnimationFrameAt = 0L

    fun updateInput(
        events: List<Event>,
        location: GeoPoint,
        available: Boolean,
        select: (Event) -> Unit,
        group: (List<Event>) -> Unit,
    ) {
        currentEvents = events
        currentLocation = location
        currentLocationAvailable = available
        onSelect = select
        onGroup = group
    }

    fun needsRebuild(events: List<Event>, location: GeoPoint, available: Boolean): Boolean =
        lastEvents != events || lastLocation != location || lastLocationAvailable != available

    fun syncAnimations(map: MapView) {
        val needed = drawables.filterIsInstance<EventMarkerDrawable>().any { it.animated }
        if (!needed || detached || paused || interacting) {
            animator?.cancel()
            return
        }
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1800L
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    val frameAt = android.os.SystemClock.uptimeMillis()
                    if (frameAt - lastAnimationFrameAt < 33L) return@addUpdateListener
                    if (!paused && !detached) {
                        lastAnimationFrameAt = frameAt
                        animationProgress = it.animatedValue as Float
                        map.invalidate()
                    }
                }
            }
        }
        if (animator?.isStarted != true) animator?.start()
    }

    fun stop() {
        drawables.forEach { it.stop() }
        drawables.clear()
        animator?.cancel()
        animator = null
    }
}

private fun installMapListeners(map: MapView, saveZoom: (Double) -> Unit) {
    map.setMapListener(object : MapListener {
        override fun onScroll(event: ScrollEvent): Boolean {
            val state = map.tag as? MarkerRenderState ?: return false
            state.cameraLat = map.mapCenter.latitude
            state.cameraLng = map.mapCenter.longitude
            return true
        }

        override fun onZoom(event: ZoomEvent): Boolean {
            map.post {
                val state = map.tag as? MarkerRenderState ?: return@post
                if (state.detached) return@post
                val zoom = map.zoomLevelDouble
                saveZoom(zoom)
                if (zoom < 12.0) clearPreview(map)
                if (state.lastZoom.isNaN() || kotlin.math.abs(zoom - state.lastZoom) >= 0.4) {
                    rebuildMarkers(
                        map,
                        state.currentEvents,
                        state.currentLocation,
                        state.currentLocationAvailable,
                        state.onSelect,
                        state.onGroup,
                    )
                }
            }
            return true
        }
    })
}

private fun rebuildMarkers(
    map: MapView,
    events: List<Event>,
    userLocation: GeoPoint,
    locationAvailable: Boolean,
    onSelect: (Event) -> Unit,
    onGroup: (List<Event>) -> Unit,
) {
    val renderState = map.tag as? MarkerRenderState ?: MarkerRenderState().also { map.tag = it }
    if (renderState.detached) return
    renderState.lastEvents = events
    renderState.lastLocation = userLocation
    renderState.lastLocationAvailable = locationAvailable
    renderState.lastZoom = map.zoomLevelDouble
    renderState.drawables.clear()
    map.overlays.clear()
    val locationMarker = Marker(map)
    locationMarker.position = userLocation
    locationMarker.title = if (locationAvailable) "Вы здесь" else "Геолокация недоступна"
    locationMarker.icon = UserLocationDrawable(map, locationAvailable)
    locationMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    locationMarker.setOnMarkerClickListener { _, _ -> true }
    map.overlays.add(locationMarker)
    val selectedEvents = selectMapEvents(events)
    var animatedMarkers = 0
    clusterEvents(selectedEvents, map.zoomLevelDouble).forEach { group ->
        val event = group.events.first()
        val marker = Marker(map)
        marker.position = group.center
        marker.relatedObject = event
        marker.title = if (group.events.size == 1) event.title else "Событий: ${group.events.size}"
        val isMulti = group.events.size > 1 && map.zoomLevelDouble >= 14.0
        val drawable = when {
            group.events.size == 1 -> createEventMarkerDrawable(
                map,
                event,
                renderState.selectedEventId == event.id,
                animationAllowed = animatedMarkers < 6,
            ) { renderState.animationProgress }.also {
                if (it is EventMarkerDrawable && it.animated) animatedMarkers++
            }
            isMulti -> MultiMarkerDrawable(map, group.events)
            else -> ClusterMarkerDrawable(map, group.events)
        }
        renderState.drawables += drawable
        marker.icon = drawable
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        if (group.events.size == 1) marker.infoWindow = EventPreviewWindow(map, onSelect)
        marker.setOnMarkerClickListener { clicked, _ ->
            when {
                group.events.size > 1 && !isMulti -> {
                    map.controller.setZoom((map.zoomLevelDouble + 2.5).coerceAtMost(18.0))
                    map.controller.animateTo(group.center)
                }
                group.events.size > 1 -> onGroup(group.events)
                renderState.selectedEventId == event.id && clicked.isInfoWindowShown -> onSelect(event)
                else -> {
                    map.overlays.filterIsInstance<Marker>().forEach { it.closeInfoWindow() }
                    renderState.selectedEventId = event.id
                    clicked.icon = createEventMarkerDrawable(map, event, true) { renderState.animationProgress }.also {
                        renderState.drawables += it
                    }
                    map.controller.animateTo(clicked.position)
                    clicked.showInfoWindow()
                    map.invalidate()
                }
            }
            true
        }
        map.overlays.add(marker)
    }
    if (map.zoomLevelDouble >= 12.0) {
        renderState.selectedEventId?.let { selectedId ->
            map.overlays.filterIsInstance<Marker>().firstOrNull {
                (it.relatedObject as? Event)?.id == selectedId && it.infoWindow != null
            }?.showInfoWindow()
        }
    }
    renderState.syncAnimations(map)
    map.invalidate()
}

private fun clearPreview(map: MapView) {
    (map.tag as? MarkerRenderState)?.selectedEventId = null
    map.overlays.filterIsInstance<Marker>().forEach { it.closeInfoWindow() }
}

private class MapLocationController(
    private val context: Context,
    private val onLocation: (GeoPoint) -> Unit,
    private val onUnavailable: () -> Unit,
) {
    private val client = LocationServices.getFusedLocationProviderClient(context)
    private val handler = Handler(Looper.getMainLooper())
    private var cancellation: CancellationTokenSource? = null
    private var lastPoint: GeoPoint? = null
    private var started = false

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { accept(it) }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any {
            ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (!granted) {
            onUnavailable()
            return
        }
        started = true
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 12_000L).build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        val source = CancellationTokenSource()
        cancellation = source
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, source.token)
            .addOnSuccessListener { location: Location? -> location?.let { accept(it) } }
        handler.postDelayed({
            if (lastPoint == null) {
                source.cancel()
                onUnavailable()
            }
        }, 6_000L)
    }

    private fun accept(location: Location) {
        val point = GeoPoint(location.latitude, location.longitude)
        val previous = lastPoint
        if (previous != null && kotlin.math.abs(previous.latitude - point.latitude) <= 0.0001 &&
            kotlin.math.abs(previous.longitude - point.longitude) <= 0.0001
        ) return
        lastPoint = point
        onLocation(point)
    }

    fun stop() {
        started = false
        cancellation?.cancel()
        handler.removeCallbacksAndMessages(null)
        client.removeLocationUpdates(callback)
    }
}
