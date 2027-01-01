package dev.xyzlab.mountpoint

import android.app.Application
import coil3.ImageLoader
import kotlinx.coroutines.launch
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dev.xyzlab.mountpoint.data.AppDatabase
import dev.xyzlab.mountpoint.data.KeystoreSecretStore
import dev.xyzlab.mountpoint.data.SecretStore
import dev.xyzlab.mountpoint.data.SettingsStore
import dev.xyzlab.mountpoint.playon.PlayOn
import dev.xyzlab.mountpoint.smb.Discovery
import dev.xyzlab.mountpoint.smb.RemoteImageFetcher
import dev.xyzlab.mountpoint.smb.SmbPool
import dev.xyzlab.mountpoint.transfer.TransferManager

class MountpointApp : Application(), SingletonImageLoader.Factory {
    val db: AppDatabase by lazy { AppDatabase.create(this) }
    val secrets: SecretStore by lazy { KeystoreSecretStore(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val pool: SmbPool by lazy { SmbPool({ secrets.get(it) }) }
    val discovery: Discovery by lazy { Discovery(this) }
    val transfers: TransferManager by lazy { TransferManager(this, pool, db) }
    val playOn: PlayOn by lazy { PlayOn(this) }
    val sleep = dev.xyzlab.mountpoint.media.SleepTimer()
    val chapters: dev.xyzlab.mountpoint.media.ChapterCache by lazy { dev.xyzlab.mountpoint.media.ChapterCache(this) }
    val playlists: dev.xyzlab.mountpoint.media.Playlists by lazy { dev.xyzlab.mountpoint.media.Playlists(this) }
    val appScope = kotlinx.coroutines.MainScope()

    override fun onCreate() {
        super.onCreate()
        transfers.clearShareCache()
        playOn.initialize()
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { java.io.File(cacheDir, "lyrics").deleteRecursively() }
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { dev.xyzlab.mountpoint.widget.WidgetPreviews.publish(this@MountpointApp) }
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components {
            add(RemoteImageFetcher.Factory(pool))
            add(RemoteImageFetcher.Key)
            add(dev.xyzlab.mountpoint.smb.MediaArtFetcher.Factory(this@MountpointApp))
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .crossfade(true)
        .build()
}
