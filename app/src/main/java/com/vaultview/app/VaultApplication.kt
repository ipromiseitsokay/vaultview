package com.vaultview.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import com.vaultview.app.data.Downloads
import com.vaultview.app.data.Favorites
import com.vaultview.app.data.Settings
import com.vaultview.app.data.Vimm

class VaultApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        com.vaultview.app.data.CrashLog.install(this)
        Vimm.init(this)
        com.vaultview.app.data.Catalog.init(this, kotlinx.coroutines.MainScope())
        Favorites.init(this)
        Settings.init(this)
        // Crashed last time while the bottom-screen deck was up: start without it, so the app opens.
        if (com.vaultview.app.data.CrashLog.crashedWithDeck()) Settings.updateSecondScreen(false)
        Downloads.init(this)
        Sfx.init(this)
        com.vaultview.app.data.Emulators.init(this)
        com.vaultview.app.data.Playtime.init(this)
        com.vaultview.app.data.RetroAchievements.init(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Vimm.client)
        .crossfade(90)
        .allowRgb565(true) // box art has no transparency; half the memory
        .respectCacheHeaders(false)
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.30).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("art")).maxSizeBytes(1536L * 1024 * 1024).build() }
        .build()
}
