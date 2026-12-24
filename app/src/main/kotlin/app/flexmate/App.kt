package app.flexmate

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import app.flexmate.data.*

class App : Application() {
    val db by lazy { Db.open(this) }
    private val settings by lazy { Settings(this) }
    val controller by lazy { ScooterController(this, settings, PinVault(this), db.rides(), Notices(this)) }

    override fun onCreate() { super.onCreate(); look(); Look.applyTheme(this, settings.value.light) }

    /** The phone's language changed, or the app language in Android's own settings. */
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); look() }

    /** After a change of language, theme or units, everything outside the app's own screens has to follow as well. */
    fun look() {
        Look.refresh(this, settings.value)
        Notices.createChannels(this); LockWidget.refresh(this); ScooterService.refresh()
    }
}

val Context.scooter get() = (applicationContext as App).controller
