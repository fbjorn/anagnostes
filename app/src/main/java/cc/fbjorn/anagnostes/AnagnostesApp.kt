package cc.fbjorn.anagnostes

import android.app.Application
import cc.fbjorn.anagnostes.widget.LastBookWidget
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade

class AnagnostesApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.servers.start()
        OrientationLock.install(this, container.appSettings, container.appScope)
        LastBookWidget.observe(this, container.database.books(), container.appScope)
    }

    /** Covers are loaded through the same client, so authenticated catalogs show covers too. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.httpClient })) }
            .crossfade(true)
            .build()
}
