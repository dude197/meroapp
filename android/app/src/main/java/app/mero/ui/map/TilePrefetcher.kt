package app.mero.ui.map

import android.os.Handler
import android.os.Looper
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.views.MapView

class TilePrefetcher(private val mapView: MapView) {
    private val handler = Handler(Looper.getMainLooper())
    private var manager: CacheManager? = null
    private var sourceName: String? = null

    private val prefetch = Runnable {
        if (!mapView.useDataConnection() || mapView.width == 0 || mapView.height == 0) return@Runnable
        val tileSource = mapView.tileProvider.tileSource as? OnlineTileSourceBase ?: return@Runnable
        if (!tileSource.tileSourcePolicy.acceptsBulkDownload()) return@Runnable
        val zoom = mapView.zoomLevelDouble.toInt().coerceIn(3, 18)
        val bounds = mapView.boundingBox.increaseByScale(1.4f)
        val cache = currentManager() ?: return@Runnable
        val tileCount = runCatching { cache.possibleTilesInArea(bounds, zoom, zoom) }.getOrElse { return@Runnable }
        if (tileCount == 0 || tileCount > 90) return@Runnable
        cache.cancelAllJobs()
        cache.downloadAreaAsyncNoUI(mapView.context, bounds, zoom, zoom, NoOpCallback)
    }

    fun schedule() {
        handler.removeCallbacks(prefetch)
        handler.postDelayed(prefetch, 450L)
    }

    fun cancel() {
        handler.removeCallbacks(prefetch)
        manager?.cancelAllJobs()
    }

    private fun currentManager(): CacheManager? {
        val currentSourceName = mapView.tileProvider.tileSource.name()
        if (manager == null || sourceName != currentSourceName) {
            manager?.cancelAllJobs()
            manager = runCatching { CacheManager(mapView) }.getOrNull()
            sourceName = currentSourceName
        }
        return manager
    }

    private object NoOpCallback : CacheManager.CacheManagerCallback {
        override fun onTaskComplete() = Unit
        override fun updateProgress(progress: Int, count: Int, failed: Int, total: Int) = Unit
        override fun downloadStarted() = Unit
        override fun setPossibleTilesInArea(count: Int) = Unit
        override fun onTaskFailed(count: Int) = Unit
    }
}
