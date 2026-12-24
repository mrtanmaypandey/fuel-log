package app.fuellog.ui.common

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The app's own language choice, applied on every Android version (per-app language settings
 * only exist from Android 13, and many head units run older versions).
 */
object AppLocale {
    fun wrap(base: Context): Context {
        val tag = base.getSharedPreferences("fuellog", Context.MODE_PRIVATE).getString("language", null).orEmpty()
        if (tag.isEmpty()) {
            // Back to the phone's language: undo any earlier in-app choice for date and number formats.
            val system = base.resources.configuration.locales.get(0)
            if (Locale.getDefault() != system) Locale.setDefault(system)
            return base
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}

/** For code outside Compose (notifications, toasts, workers): a context in the app's chosen language. */
fun Context.localized(): Context = AppLocale.wrap(this)
