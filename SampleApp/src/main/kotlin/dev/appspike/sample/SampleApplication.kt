package dev.appspike.sample

import android.app.Application
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import dev.appspike.AppSpike
import dev.appspike.InitResult
import dev.appspike.remoteconfig.AppSpikeRemoteConfig
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * The sample's in-app defaults. They serve until a fetched template is activated, and as a
 * fallback for keys the template does not define.
 *
 * Registered at startup *and* re-applied by Reset, so the all-values screen after a reset
 * shows this set with `(default)` sources rather than an empty list.
 */
fun applySampleDefaults() {
    AppSpikeRemoteConfig.setDefaults(
        mapOf(
            "welcome_message" to "Hello from defaults",
            "feature_enabled" to false,
            "max_retries" to 3L,
            "price_multiplier" to 1.0,
            // Platform-specific extra: Android/KMP accept ByteArray defaults, which the SDK
            // preserves byte for byte and hands back via getValue().asByteArray().
            "binary_payload" to byteArrayOf(0x41, 0x53, 0x01, 0x02),
        ),
    )
}

/**
 * Setup state the UI renders, so an unreplaced API key or a failed initialize is visible on
 * screen instead of only in logcat.
 */
object SampleSetup {
    val status = mutableStateOf("Initializing…")

    /** The session line: `No session yet` until the SDK has a session, then `Session ready`. */
    val session = mutableStateOf(sessionLine())

    /** The result of the fetch the session-ready listener runs. */
    val sessionFetchStatus = mutableStateOf("")

    /** True once the stored config has loaded: values are read only from then on. */
    val storedConfigLoaded = mutableStateOf(false)

    /** Bumped when the config may have changed, so the screens read the values again. */
    val revision = mutableIntStateOf(0)

    fun sessionLine(): String = if (AppSpike.isSessionReady) "Session ready" else "No session yet"
}

class SampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Defaults go in before initialize so the first frame already has values.
        applySampleDefaults()

        // Registered before initialize, so the session is never missed. On an offline start
        // the first initialize answer is an error and the SDK keeps retrying by itself; this
        // listener is how the app learns a retry succeeded. It runs once, on the main thread,
        // and fetches what the launch could not: fetchAndActivate() keeps the minimum fetch
        // interval, as a real app should.
        AppSpike.addOnSessionReadyListener {
            SampleSetup.session.value = SampleSetup.sessionLine()
            scope.launch {
                SampleSetup.sessionFetchStatus.value = try {
                    val changed = AppSpikeRemoteConfig.fetchAndActivate()
                    if (changed) "Fetched from remote" else "Using cached data"
                } catch (exception: Exception) {
                    "Failed: ${exception.message}"
                }
                SampleSetup.revision.intValue++
            }
        }

        if (APPSPIKE_API_KEY == API_KEY_PLACEHOLDER) {
            val message = "Not initialized — set your API key in $API_KEY_LOCATION"
            SampleSetup.status.value = message
            SampleSetup.storedConfigLoaded.value = true
            Log.w("AppSpike", message)
            return
        }

        AppSpike.initialize(
            context = this,
            apiKey = APPSPIKE_API_KEY,
            modules = listOf(AppSpikeRemoteConfig),
        ) { result ->
            when (result) {
                is InitResult.Success -> {
                    SampleSetup.status.value = "Initialized"
                    Log.d("AppSpike", "Initialized")
                }

                is InitResult.Error -> {
                    SampleSetup.status.value = "Init failed: ${result.message}"
                    Log.e("AppSpike", "Init failed: ${result.message}")
                }
            }
        }

        // Waits for the config stored on the device, never for the server's answer, so an
        // offline start shows the last activated values (or the defaults) at once.
        scope.launch {
            AppSpikeRemoteConfig.ensureInitialized()
            SampleSetup.storedConfigLoaded.value = true
            SampleSetup.revision.intValue++
        }
    }

    private val scope = MainScope()
}
