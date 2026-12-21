package com.iratunnel.app

import android.app.Application
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.getSystemService
import com.iratunnel.app.data.storage.ProfileRepository
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import java.io.File
import java.util.Locale

class IraTunnelApplication : Application() {

    lateinit var repository: ProfileRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        repository = ProfileRepository(this)
    }

    fun initializeLibbox() {
        val baseDir = filesDir
        val workingDir = getExternalFilesDir(null) ?: filesDir
        val tempDir = cacheDir
        File(workingDir, "logs").mkdirs()

        val options = SetupOptions().apply {
            basePath = baseDir.path
            workingPath = workingDir.path
            tempPath = tempDir.path
            fixAndroidStack = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
            commandServerListenPort = 0
            commandServerSecret = ""
            logMaxLines = 300
            debug = BuildConfig.DEBUG
            crashReportSource = "IRA-TUNNEL"
            appVersion = BuildConfig.VERSION_NAME
            appMarketingVersion = BuildConfig.VERSION_NAME
            oomKillerEnabled = true
            oomKillerDisabled = false
            oomMemoryLimit = 0L
            powerReportEnabled = false
            platformMetadata = "{}"
        }
        Libbox.setup(options)
        runCatching {
            Libbox.setLocale(Locale.getDefault().toLanguageTag().replace("-", "_"))
        }
    }

    val connectivity: ConnectivityManager
        get() = getSystemService()!!

    val notificationManager: NotificationManager
        get() = getSystemService()!!

    val wifiManager: WifiManager
        get() = applicationContext.getSystemService()!!

    val powerManager: PowerManager
        get() = getSystemService()!!

    companion object {
        lateinit var instance: IraTunnelApplication
            private set
    }
}
