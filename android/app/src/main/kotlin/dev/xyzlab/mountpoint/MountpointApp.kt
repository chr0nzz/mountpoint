package dev.xyzlab.mountpoint

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dev.xyzlab.mountpoint.data.AppDatabase
import dev.xyzlab.mountpoint.data.KeystoreSecretStore
import dev.xyzlab.mountpoint.data.SecretStore
import dev.xyzlab.mountpoint.data.SettingsStore
import dev.xyzlab.mountpoint.smb.Discovery
import dev.xyzlab.mountpoint.smb.RemoteImageFetcher
import dev.xyzlab.mountpoint.smb.SmbPool

class MountpointApp : Application(), SingletonImageLoader.Factory {
    lateinit var db: AppDatabase
    lateinit var secrets: SecretStore
    lateinit var settings: SettingsStore
    lateinit var pool: SmbPool
    lateinit var discovery: Discovery

    override fun onCreate() {
        super.onCreate()
        db = AppDatabase.create(this)
        secrets = KeystoreSecretStore(this)
        settings = SettingsStore(this)
        pool = SmbPool({ secrets.get(it) })
        discovery = Discovery(this)
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components {
            add(RemoteImageFetcher.Factory(pool))
            add(RemoteImageFetcher.Key)
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .crossfade(true)
        .build()
}
