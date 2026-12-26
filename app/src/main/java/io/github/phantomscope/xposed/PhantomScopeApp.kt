package io.github.phantomscope.xposed

import android.app.Application
import com.topjohnwu.superuser.Shell
import io.github.phantomscope.xposed.core.ConfigManager

class PhantomScopeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_REDIRECT_STDERR)
                .setTimeout(10)
        )
        ConfigManager.init(this)
    }
}
