package app.mero.ui

import android.Manifest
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
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.ui.draw.rotate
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
import app.mero.BuildConfig
import app.mero.R
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.map.CalloutController
import app.mero.ui.map.EventClusterer
import app.mero.ui.map.EventsOverlay
import app.mero.ui.map.TilePrefetcher
import app.mero.ui.map.distanceMeters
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
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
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
    city: String?,
    updating: Boolean,
    loadFailed: Boolean,
    events: List<Event>,
    location: UserLocation?,
    locationEnabled: Boolean,
    onSelect: (Event) -> Unit,
    onLocationChange: (Double, Double) -> Unit,
    onLocationEnabledChange: (Boolean) -> Unit,
    onRetry: () -> Unit,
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
    var bottomPanelHeight by remember { mutableIntStateOf(0) }
    var topOverlayHeight by remember { mutableIntStateOf(0) }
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
    val orderedEvents = sortEventsForPanel(filtered, location)
    val activeFilterCount = (if (query.isNotBlank()) 1 else 0) +
        (if (selectedCategories.isNotEmpty()) 1 else 0) +
        (if (selectedDate != "Все") 1 else 0) +
        (if (distanceEnabled) 1 else 0) +
        (if (freeOnly) 1 else 0)
    val cityName = city?.trim().orEmpty()
    val cityEvent = events.firstOrNull { it.city.equals(cityName, ignoreCase = true) }
    LaunchedEffect(cityName, cityEvent?.id, locationAvailable, mapView, followLocation) {
        val map = mapView ?: return@LaunchedEffect
        if (!followLocation || locationAvailable != false || cityName.isBlank()) return@LaunchedEffect
        val center = when {
            cityName.equals("Москва", ignoreCase = true) -> MoscowFallback
            cityEvent != null -> GeoPoint(cityEvent.lat, cityEvent.lng)
            else -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION")
                    android.location.Geocoder(context).getFromLocationName(cityName, 1)
                        ?.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
                } catch (_: java.io.IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        } ?: return@LaunchedEffect
        if (followLocation && locationAvailable == false) {
            displayedLocation = center
            cameraLat = center.latitude
            cameraLng = center.longitude
            map.controller.animateTo(center)
        }
    }

    val locationPermissions = remember {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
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
        if (locationPermissions.any { ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            locationController.start()
        } else {
            permissionLauncher.launch(locationPermissions)
        }
    }
    DisposableEffect(Unit) { onDispose { locationController.stop() } }
    DisposableEffect(lifecycleOwner, locationEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    mapView?.onResume()
                    (mapView?.tag as? MapRuntime)?.overlay?.setPaused(false)
                    (mapView?.tag as? MapRuntime)?.prefetcher?.schedule()
                    if (locationEnabled) locationController.start()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    mapView?.let { map ->
                        val runtime = map.tag as? MapRuntime
                        if (runtime != null) {
                            cameraLat = runtime.cameraLat
                            cameraLng = runtime.cameraLng
                            cameraZoom = map.zoomLevelDouble
                            runtime.overlay.setPaused(true)
                            runtime.prefetcher.cancel()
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
        fun updateOnline() {
            online = manager.activeNetwork?.let {
                manager.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } == true
        }
        updateOnline()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { updateOnline() }
            override fun onLost(network: Network) { updateOnline() }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { updateOnline() }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().clipToBounds().background(MeroColors.Background),
    ) {
        val compactHeight = maxHeight < 500.dp
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val cacheRoot = File(viewContext.cacheDir, "osmdroid").apply { mkdirs() }
                Configuration.getInstance().apply {
                    userAgentValue = "${BuildConfig.APPLICATION_ID}/1.0"
                    osmdroidBasePath = cacheRoot
                    osmdroidTileCache = File(cacheRoot, "tiles").apply { mkdirs() }
                    tileFileSystemCacheMaxBytes = 100L * 1024 * 1024
                    tileFileSystemCacheTrimBytes = 80L * 1024 * 1024
                    expirationOverrideDuration = 6 * 60 * 60 * 1000L
                    cacheMapTileCount = 96
                    cacheMapTileOvershoot = 48
                    tileDownloadThreads = 4
                    tileDownloadMaxQueueSize = 48
                    tileFileSystemThreads = 2
                }
                org.osmdroid.tileprovider.MapTileProviderBase.setApproximationBackgroundColor(
                    android.graphics.Color.rgb(17, 17, 17),
                )
                val frame = FrameLayout(viewContext)
                val cartoTileSource = CartoDarkTileSource(viewContext.resources.displayMetrics.density >= 2f)
                val map = MapView(viewContext).apply {
                    setTileSource(cartoTileSource)
                    setTilesScaledToDpi(true)
                    maxZoomLevel = 19.0
                    setBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
                    overlayManager.tilesOverlay.setLoadingBackgroundColor(android.graphics.Color.rgb(17, 17, 17))
                    overlayManager.tilesOverlay.setLoadingLineColor(android.graphics.Color.rgb(17, 17, 17))
                    setMultiTouchControls(true)
                    controller.setZoom(cameraZoom)
                    controller.setCenter(GeoPoint(cameraLat, cameraLng))
                }
                val calloutView = LayoutInflater.from(viewContext).inflate(R.layout.view_callout, frame, false)
                val overlay = EventsOverlay(viewContext)
                val callout = CalloutController(map, calloutView, viewContext.resources.displayMetrics.density)
                val initialLat = cameraLat
                val initialLng = cameraLng
                val runtime = MapRuntime(map, overlay, callout, cartoTileSource).apply {
                    tileSourceName = "carto"
                    cameraLat = initialLat
                    cameraLng = initialLng
                }
                map.tag = runtime
                frame.addView(map, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                frame.addView(
                    calloutView,
                    FrameLayout.LayoutParams(
                        (230 * viewContext.resources.displayMetrics.density).toInt(),
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                overlay.onEventTap = { event ->
                    overlay.select(event.id)
                    runtime.setSelectedEvent(event.id)
                    callout.show(event)
                }
                overlay.onEventOpen = onSelect
                overlay.onMultiTap = { events ->
                    EventListBottomSheetDialogFragment.show(activity, events.map { it.id })
                }
                overlay.onClusterZoom = { center ->
                    map.controller.setZoom((map.zoomLevelDouble + 2.5).coerceAtMost(16.0))
                    map.controller.animateTo(center)
                }
                overlay.onEmptyTap = {
                    runtime.setSelectedEvent(null)
                    callout.hide()
                }
                callout.onOpen = onSelect
                overlay.attach(map)
                map.setOnTouchListener { _, motionEvent ->
                    when (motionEvent.action) {
                        MotionEvent.ACTION_DOWN -> overlay.setInteracting(true)
                        MotionEvent.ACTION_MOVE -> followLocation = false
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> map.postDelayed({
                            overlay.setInteracting(false)
                        }, 300L)
                    }
                    false
                }
                installMapListeners(
                    map = map,
                    saveZoom = { cameraZoom = it },
                    onViewportChanged = { runtime.prefetcher.schedule() },
                )
                map.post { runtime.prefetcher.schedule() }
                frame
            },
            update = { frame ->
                val map = frame.getChildAt(0) as MapView
                mapView = map
                val runtime = map.tag as MapRuntime
                val sourceName = if (useOsmFallback) "osm" else "carto"
                if (runtime.tileSourceName != sourceName) {
                    map.setTileSource(if (useOsmFallback) TileSourceFactory.MAPNIK else runtime.cartoTileSource)
                    map.setTilesScaledToDpi(!useOsmFallback)
                    runtime.tileSourceName = sourceName
                    runtime.prefetcher.schedule()
                }
                map.overlayManager.tilesOverlay.setColorFilter(if (useOsmFallback) DarkOsmColorFilter else null)
                val loadingColor = if (useOsmFallback) 230 else 17
                map.overlayManager.tilesOverlay.setLoadingBackgroundColor(
                    android.graphics.Color.rgb(loadingColor, loadingColor, loadingColor),
                )
                map.overlayManager.tilesOverlay.setLoadingLineColor(
                    android.graphics.Color.rgb(loadingColor, loadingColor, loadingColor),
                )
                runtime.updateEvents(filtered)
                runtime.overlay.setUserLocation(displayedLocation, locationAvailable != true)
                if (runtime.callout.selectedEventId() !in filtered.map { it.id }) {
                    runtime.callout.hide()
                    runtime.setSelectedEvent(null)
                }
                runtime.callout.setReservedInsets(topOverlayHeight.toFloat(), bottomPanelHeight.toFloat())
                runtime.callout.reposition()
            },
            onRelease = { frame ->
                val map = frame.getChildAt(0) as MapView
                val runtime = map.tag as MapRuntime
                runtime.detached = true
                runtime.prefetcher.cancel()
                runtime.overlay.detach()
                runtime.callout.hide()
                map.onDetach()
            },
        )

        Row(
            Modifier.fillMaxWidth().onSizeChanged { topOverlayHeight = it.height }
                .statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            Box {
                IconButton(
                    onClick = { showFilters = true },
                    modifier = Modifier.background(MeroColors.Surface.copy(alpha = 0.82f), RoundedCornerShape(12.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                ) {
                    Icon(painterResource(R.drawable.ic_filter), "Фильтры и поиск", tint = MeroColors.Event, modifier = Modifier.size(24.dp))
                }
                if (activeFilterCount > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).size(18.dp)
                            .background(MeroColors.Event, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$activeFilterCount", style = MeroType.Caption, color = MeroColors.OnEvent)
                    }
                }
            }
        }

        IconButton(
            onClick = {
                followLocation = true
                if (!locationEnabled) {
                    onLocationEnabledChange(true)
                } else if (locationPermissions.any {
                        ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    }
                ) {
                    if (locationAvailable == true) {
                        mapView?.controller?.animateTo(displayedLocation)
                    } else {
                        locationAvailable = null
                        locationController.retry()
                    }
                } else {
                    permissionLauncher.launch(locationPermissions)
                }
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
                    .background(MeroColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Нет сети. Доступны только сохранённые тайлы.", style = MeroType.Body, color = MeroColors.Text)
                Spacer(Modifier.height(12.dp))
                MeroPrimaryButton("Повторить", {
                    mapView?.onResume()
                    onRetry()
                })
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { bottomPanelHeight = it.height }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable {
                    if (compactHeight) {
                        EventListBottomSheetDialogFragment.show(activity, orderedEvents.map { it.id })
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
                    ExpandEventsIcon(expanded = false)
                }
            } else {
                Box(Modifier.padding(top = 8.dp).size(34.dp, 3.dp).align(Alignment.CenterHorizontally)
                    .background(MeroColors.Divider, RoundedCornerShape(2.dp)))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (location != null) "Рядом с вами · ${orderedEvents.size}" else "События · ${orderedEvents.size}",
                        style = MeroType.PanelTitle,
                        color = MeroColors.Text,
                        modifier = Modifier.weight(1f),
                    )
                    ExpandEventsIcon(expanded = nearbyExpanded)
                }
            }
            if (updating) {
                Text(
                    "Загружаем события…",
                    style = MeroType.Meta,
                    color = MeroColors.SecondaryText,
                    modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
                )
            } else if (loadFailed) {
                MeroTextButton("Повторить загрузку событий", onRetry)
            }
            if (!compactHeight && nearbyExpanded && filtered.isEmpty() && !updating && !loadFailed) {
                Text(
                    "События не найдены. Измените поиск или фильтры.",
                    style = MeroType.Meta,
                    color = MeroColors.SecondaryText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else if (!compactHeight && nearbyExpanded) {
                orderedEvents.take(2).forEachIndexed { index, event ->
                    EventRow(event, { onSelect(event) }, location = location)
                    if (index == 0 && orderedEvents.size > 1) MeroDividerLine()
                }
                if (orderedEvents.size > 2) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MeroTextButton("Все события: ${orderedEvents.size}", {
                            EventListBottomSheetDialogFragment.show(activity, orderedEvents.map { it.id })
                        })
                    }
                }
            }
        }
    }

    if (showFilters) {
        ModalBottomSheet(onDismissRequest = { showFilters = false }, containerColor = MeroColors.Background) {
            DarkSheetSystemBars()
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Фильтры",
                        style = MeroType.ScreenTitle,
                        color = MeroColors.Text,
                        modifier = Modifier.weight(1f),
                    )
                    if (activeFilterCount > 0) {
                        MeroTextButton("Сбросить", {
                            selectedCategoriesCsv = ""
                            selectedDate = "Все"
                            distanceEnabled = false
                            distanceKm = 5f
                            freeOnly = false
                            query = ""
                        }, MeroColors.SecondaryText)
                    }
                    IconButton(onClick = { showFilters = false }) {
                        Icon(painterResource(R.drawable.ic_close), "Закрыть фильтры", tint = MeroColors.SecondaryText)
                    }
                }
                MeroTextField(query, { query = it }, "Поиск событий", Modifier.fillMaxWidth(), R.drawable.ic_search)
                Spacer(Modifier.height(22.dp))
                Text("Категории", style = MeroType.PanelTitle, color = MeroColors.Text)
                Spacer(Modifier.height(10.dp))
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
                Spacer(Modifier.height(22.dp))
                Text("Дата", style = MeroType.PanelTitle, color = MeroColors.Text)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Все", "Сегодня", "Завтра", "Выходные").forEach { date ->
                        MeroChip(date, selectedDate == date, { selectedDate = date })
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("Дополнительно", style = MeroType.PanelTitle, color = MeroColors.Text)
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MeroColors.Surface)) {
                    SettingSwitchRow(
                        title = "Радиус поиска",
                        subtitle = if (location == null) "Нужна геолокация" else "Не дальше ${distanceKm.toInt()} км от вас",
                        checked = distanceEnabled,
                        onCheckedChange = { distanceEnabled = it },
                        enabled = location != null,
                    )
                    if (distanceEnabled && location != null) {
                        Column(Modifier.padding(horizontal = 16.dp)) {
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
                            Row(Modifier.fillMaxWidth()) {
                                Text("1 км", style = MeroType.Caption, color = MeroColors.SecondaryText)
                                Spacer(Modifier.weight(1f))
                                Text("20 км", style = MeroType.Caption, color = MeroColors.SecondaryText)
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    MeroDividerLine()
                    SettingSwitchRow(
                        title = "Только бесплатные",
                        subtitle = "Стоимость участия 0 ₽",
                        checked = freeOnly,
                        onCheckedChange = { freeOnly = it },
                    )
                }
                Spacer(Modifier.height(24.dp))
                MeroPrimaryButton("Показать события: ${filtered.size}", { showFilters = false }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ExpandEventsIcon(expanded: Boolean) {
    Box(
        Modifier.size(36.dp).background(MeroColors.Event.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_chevron_up),
            contentDescription = if (expanded) "Скрыть список" else "Показать список",
            tint = MeroColors.Event,
            modifier = Modifier.size(22.dp).rotate(if (expanded) 180f else 0f),
        )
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

internal fun sortEventsForPanel(events: List<Event>, location: UserLocation?): List<Event> =
    events.sortedWith(
        compareBy<Event> { event ->
            location?.let { distanceMeters(it.lat, it.lng, event.lat, event.lng) } ?: 0.0
        }.thenBy { event ->
            runCatching { Instant.parse(event.startAt) }.getOrElse { Instant.MAX }
        },
    )

private class CartoDarkTileSource(retina: Boolean) : OnlineTileSourceBase(
    "CartoDB Dark",
    0,
    18,
    256,
    ".png",
    arrayOf("https://basemaps.cartocdn.com/dark_all/"),
    "© OpenStreetMap contributors © CARTO",
    TileSourcePolicy(4, TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL),
) {
    private val filenameSuffix = if (retina) "@2x.png" else ".png"

    override fun getTileURLString(tileIndex: Long): String =
        baseUrl + MapTileIndex.getZoom(tileIndex) + "/" + MapTileIndex.getX(tileIndex) + "/" + MapTileIndex.getY(tileIndex) + filenameSuffix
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
    }.getOrElse { return true }
    return try {
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.setRequestProperty("User-Agent", "Mero/1.0")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return true
        val digest = MessageDigest.getInstance("SHA-256").digest(connection.inputStream.readBytes())
        digest.toHexString() == "cc3f31364a735d9a8179af36b3db7617cdff8bdb0248654ebcc3df91607abedc"
    } catch (_: Exception) {
        true
    } finally {
        connection.disconnect()
    }
}

private fun ByteArray.toHexString() = joinToString("") { "%02x".format(it) }

private class MapRuntime(
    val map: MapView,
    val overlay: EventsOverlay,
    val callout: CalloutController,
    val cartoTileSource: OnlineTileSourceBase,
) {
    val prefetcher = TilePrefetcher(map)
    var tileSourceName: String? = null
    var cameraLat = MoscowFallback.latitude
    var cameraLng = MoscowFallback.longitude
    var detached = false
    private var currentEvents: List<Event> = emptyList()
    private var lastEvents: List<Event>? = null
    private var lastZoom = Double.NaN
    private var selectedEventId: String? = null

    fun setSelectedEvent(eventId: String?) {
        if (selectedEventId == eventId) return
        selectedEventId = eventId
        overlay.select(eventId)
        updateEvents(currentEvents, force = true)
    }

    fun updateEvents(events: List<Event>, force: Boolean = false) {
        currentEvents = events
        val zoom = map.zoomLevelDouble
        if (force || lastEvents != events || lastZoom.isNaN() || kotlin.math.abs(zoom - lastZoom) >= 0.4) {
            overlay.updateItems(EventClusterer.build(events, zoom, selectedEventId), zoom)
            lastEvents = events
            lastZoom = zoom
            map.postInvalidate()
        }
    }

    fun refreshForZoom() {
        updateEvents(currentEvents, force = true)
    }
}

private fun installMapListeners(
    map: MapView,
    saveZoom: (Double) -> Unit,
    onViewportChanged: () -> Unit,
) {
    map.setMapListener(object : MapListener {
        override fun onScroll(event: ScrollEvent): Boolean {
            val runtime = map.tag as? MapRuntime ?: return false
            runtime.cameraLat = map.mapCenter.latitude
            runtime.cameraLng = map.mapCenter.longitude
            runtime.callout.reposition()
            onViewportChanged()
            return true
        }

        override fun onZoom(event: ZoomEvent): Boolean {
            map.post {
                val runtime = map.tag as? MapRuntime ?: return@post
                if (runtime.detached) return@post
                val zoom = map.zoomLevelDouble
                saveZoom(zoom)
                runtime.refreshForZoom()
                runtime.callout.reposition()
                onViewportChanged()
            }
            return true
        }
    })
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

    fun retry() {
        stop()
        start()
    }

    fun stop() {
        started = false
        lastPoint = null
        cancellation?.cancel()
        handler.removeCallbacksAndMessages(null)
        client.removeLocationUpdates(callback)
    }
}
