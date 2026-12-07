package com.friday.assistant.core.tools

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.friday.assistant.core.files.FileOperations
import com.friday.assistant.core.security.RiskLevel
import com.friday.assistant.core.security.SecureVault
import com.friday.assistant.core.security.SecurityApprovalManager
import com.friday.assistant.data.preferences.FridayPreferences
import com.friday.assistant.service.ReminderReceiver
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Factory registering all real, verifiable Android, Web, Live Data, Media, and Integration tools.
 */
object FridayToolFactory {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun registerAll(
        registry: ToolRegistry,
        context: Context,
        vault: SecureVault,
        preferences: FridayPreferences,
        security: SecurityApprovalManager,
        fileOps: FileOperations
    ) {
        registry.register(WebSearchTool(vault, http))
        registry.register(WeatherTool(vault, http))
        registry.register(CricketSportsTool(vault, http))
        registry.register(CurrencyMarketTool(http))
        registry.register(TripPlannerTool(context))
        registry.register(DeviceInfoTool(context))
        registry.register(FlashlightTool(context))
        registry.register(VolumeBrightnessTool(context))
        registry.register(ConnectivitySettingsTool(context))
        registry.register(OpenAppTool(context))
        registry.register(ContactsLookupTool(context))
        registry.register(PhoneCallTool(context, security))
        registry.register(SmsTool(context, security))
        registry.register(WhatsAppDraftTool(context, security))
        registry.register(ReminderAlarmTool(context))
        registry.register(TelegramSendTool(vault, preferences, security, http))
        registry.register(GitHubApiTool(vault, security, http))
        registry.register(ImageGenTool(vault, security, http))
        registry.register(Model3DGeneratorTool(fileOps))
        registry.register(MusicSearchTool(context))
    }
}

class WebSearchTool(private val vault: SecureVault, private val http: OkHttpClient) : FridayTool {
    override val metadata = ToolMetadata(
        id = "web_search",
        name = "Live Web Search",
        category = "INFORMATION",
        description = "Search live web snippets (Serper API if configured, else DuckDuckGo Instant Answer).",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val query = args["query"].orEmpty().trim()
        if (query.isEmpty()) return@withContext ToolExecutionResult("web_search", false, false, "Missing 'query' argument.")

        val serperKey = vault.getSecret(SecureVault.SecretKey.SERPER_SEARCH_KEY)
        if (!serperKey.isNullOrBlank()) {
            val res = runCatching {
                val payload = JsonObject().apply { addProperty("q", query); addProperty("num", 5) }.toString()
                val req = Request.Builder()
                    .url("https://google.serper.dev/search")
                    .addHeader("X-API-KEY", serperKey)
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Serper HTTP ${resp.code}")
                    val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    val organic = json.getAsJsonArray("organic") ?: JsonArray()
                    organic.take(5).joinToString("\n\n") { el ->
                        val o = el.asJsonObject
                        "• ${o.get("title")?.asString}\n  ${o.get("snippet")?.asString}\n  ${o.get("link")?.asString}"
                    }.ifBlank { "No search results found via Serper." }
                }
            }
            if (res.isSuccess) return@withContext ToolExecutionResult("web_search", true, true, res.getOrThrow())
        }

        val ddgRes = runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder().url("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("DuckDuckGo HTTP ${resp.code}")
                val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val abstractText = json.get("AbstractText")?.asString.orEmpty()
                val related = json.getAsJsonArray("RelatedTopics")?.take(4)?.mapNotNull {
                    it.asJsonObject.get("Text")?.asString
                }.orEmpty()
                buildString {
                    if (abstractText.isNotBlank()) appendLine(abstractText)
                    related.forEach { appendLine("• $it") }
                }.ifBlank { "No instant summary available for '$query'. Add a Serper Search Key in Settings for full Google web results." }
            }
        }
        ddgRes.fold(
            onSuccess = { ToolExecutionResult("web_search", true, true, it) },
            onFailure = { ToolExecutionResult("web_search", false, false, "Search failed: ${it.message}") }
        )
    }
}

class WeatherTool(private val vault: SecureVault, private val http: OkHttpClient) : FridayTool {
    override val metadata = ToolMetadata(
        id = "weather_live",
        name = "Weather & Forecast",
        category = "LIVE_DATA",
        description = "Fetches real-time weather using Open-Meteo geocoding or OpenWeatherMap if key is configured.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val city = args["city"]?.takeIf { it.isNotBlank() } ?: "New Delhi"
        val owKey = vault.getSecret(SecureVault.SecretKey.WEATHER_API_KEY)
        if (!owKey.isNullOrBlank()) {
            val ow = runCatching {
                val url = "https://api.openweathermap.org/data/2.5/weather?q=${URLEncoder.encode(city, "UTF-8")}&units=metric&appid=$owKey"
                http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) error("OpenWeather HTTP ${resp.code}")
                    val j = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    val main = j.getAsJsonObject("main")
                    val desc = j.getAsJsonArray("weather")?.firstOrNull()?.asJsonObject?.get("description")?.asString ?: ""
                    "Weather in ${j.get("name")?.asString}: ${main.get("temp")?.asDouble}°C (feels like ${main.get("feels_like")?.asDouble}°C), Humidity ${main.get("humidity")?.asInt}%, $desc"
                }
            }
            if (ow.isSuccess) return@withContext ToolExecutionResult("weather_live", true, true, ow.getOrThrow())
        }

        // Keyless live Open-Meteo fallback
        runCatching {
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(city, "UTF-8")}&count=1"
            val geoJson = http.newCall(Request.Builder().url(geoUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) error("Geocoding HTTP ${resp.code}")
                JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
            }
            val first = geoJson.getAsJsonArray("results")?.firstOrNull()?.asJsonObject
                ?: error("City '$city' not found")
            val lat = first.get("latitude").asDouble
            val lon = first.get("longitude").asDouble
            val resolvedName = first.get("name").asString
            val meteoUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,wind_speed_10m"
            val meteoJson = http.newCall(Request.Builder().url(meteoUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) error("Open-Meteo HTTP ${resp.code}")
                JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
            }
            val curr = meteoJson.getAsJsonObject("current")
            "Live Weather ($resolvedName): ${curr.get("temperature_2m")?.asDouble}°C, Humidity ${curr.get("relative_humidity_2m")?.asInt}%, Wind ${curr.get("wind_speed_10m")?.asDouble} km/h"
        }.fold(
            onSuccess = { ToolExecutionResult("weather_live", true, true, it) },
            onFailure = { ToolExecutionResult("weather_live", false, false, "Weather lookup failed: ${it.message}") }
        )
    }
}

class CricketSportsTool(private val vault: SecureVault, private val http: OkHttpClient) : FridayTool {
    override val metadata = ToolMetadata(
        id = "cricket_scores",
        name = "Cricket & Live Sports",
        category = "LIVE_DATA",
        description = "Fetches live cricket scores via CricAPI when key is configured.",
        riskLevel = RiskLevel.SAFE,
        requiredApiKey = "CRICKET_API_KEY"
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val key = vault.getSecret(SecureVault.SecretKey.CRICKET_API_KEY)
            ?: return@withContext ToolExecutionResult(
                "cricket_scores",
                false,
                false,
                "Cricket API key not configured. Add a CricAPI key in Settings & API Configuration to enable live scores."
            )
        runCatching {
            val req = Request.Builder().url("https://api.cricapi.com/v1/currentMatches?apikey=$key&offset=0").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("CricAPI HTTP ${resp.code}")
                val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val list = json.getAsJsonArray("data") ?: JsonArray()
                list.take(5).joinToString("\n\n") { el ->
                    val m = el.asJsonObject
                    val name = m.get("name")?.asString ?: "Match"
                    val status = m.get("status")?.asString ?: ""
                    "$name\nStatus: $status"
                }.ifBlank { "No live matches returned right now." }
            }
        }.fold(
            onSuccess = { ToolExecutionResult("cricket_scores", true, true, it) },
            onFailure = { ToolExecutionResult("cricket_scores", false, false, "Cricket fetch failed: ${it.message}") }
        )
    }
}

class CurrencyMarketTool(private val http: OkHttpClient) : FridayTool {
    override val metadata = ToolMetadata(
        id = "currency_markets",
        name = "Currency & Crypto Markets",
        category = "LIVE_DATA",
        description = "Live FX conversion (USD/INR/EUR/GBP) and BTC/ETH crypto prices.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val base = (args["from"] ?: "USD").uppercase()
        val target = (args["to"] ?: "INR").uppercase()
        val amount = args["amount"]?.toDoubleOrNull() ?: 1.0
        runCatching {
            val fxReq = Request.Builder().url("https://open.er-api.com/v6/latest/$base").build()
            val fxText = http.newCall(fxReq).execute().use { resp ->
                if (!resp.isSuccessful) error("FX HTTP ${resp.code}")
                val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val rate = json.getAsJsonObject("rates")?.get(target)?.asDouble
                    ?: error("Currency $target unavailable")
                String.format("%.2f %s = %.2f %s (1 %s = %.4f %s)", amount, base, amount * rate, target, base, rate, target)
            }
            val cryptoReq = Request.Builder().url("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd,inr").build()
            val cryptoText = runCatching {
                http.newCall(cryptoReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching ""
                    val j = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    val btcUsd = j.getAsJsonObject("bitcoin")?.get("usd")?.asDouble
                    val ethUsd = j.getAsJsonObject("ethereum")?.get("usd")?.asDouble
                    "\nBTC: $${btcUsd ?: "?"} | ETH: $${ethUsd ?: "?"}"
                }
            }.getOrDefault("")
            fxText + cryptoText
        }.fold(
            onSuccess = { ToolExecutionResult("currency_markets", true, true, it) },
            onFailure = { ToolExecutionResult("currency_markets", false, false, "Market lookup failed: ${it.message}") }
        )
    }
}

class TripPlannerTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "trip_navigation",
        name = "Trip & Maps Navigation",
        category = "LIFESTYLE",
        description = "Launches Android Maps navigation or route preview for a destination.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val destination = args["destination"].orEmpty().trim()
        if (destination.isEmpty()) return ToolExecutionResult("trip_navigation", false, false, "Destination required.")
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(destination)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolved = intent.resolveActivity(context.packageManager) != null
        return if (resolved) {
            context.startActivity(intent)
            ToolExecutionResult("trip_navigation", true, true, "Opened Maps navigation for '$destination'.")
        } else {
            ToolExecutionResult("trip_navigation", false, false, "No maps application found to handle navigation.")
        }
    }
}

class DeviceInfoTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "device_info",
        name = "Device Telemetry & Status",
        category = "ANDROID_CONTROL",
        description = "Reads real battery level, Android OS version, RAM, and internal storage availability.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val batteryPct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
        val totalGb = (stat.blockCountLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val memInfo = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val availRamMb = memInfo.availMem / (1024 * 1024)
        val totalRamMb = memInfo.totalMem / (1024 * 1024)
        val report = buildString {
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Battery: $batteryPct%")
            appendLine("RAM: ${availRamMb}MB free / ${totalRamMb}MB total")
            appendLine(String.format("Storage: %.2f GB free / %.2f GB total", freeGb, totalGb))
        }
        return ToolExecutionResult("device_info", true, true, report)
    }
}

class FlashlightTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "flashlight",
        name = "Flashlight Control",
        category = "ANDROID_CONTROL",
        description = "Turns camera torch ON or OFF using Android CameraManager.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val enabled = args["enabled"]?.lowercase() != "false"
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull() ?: error("No camera torch available")
            cm.setTorchMode(cameraId, enabled)
            "Flashlight turned ${if (enabled) "ON" else "OFF"}."
        }.fold(
            onSuccess = { ToolExecutionResult("flashlight", true, true, it) },
            onFailure = { ToolExecutionResult("flashlight", false, false, "Flashlight failed: ${it.message}") }
        )
    }
}

class VolumeBrightnessTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "volume_brightness",
        name = "Volume & Brightness Control",
        category = "ANDROID_CONTROL",
        description = "Adjusts media/ring volume directly or sets brightness when WRITE_SETTINGS is granted.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val volPct = args["volumePercent"]?.toIntOrNull()
        val brightPct = args["brightnessPercent"]?.toIntOrNull()
        val notes = mutableListOf<String>()

        if (volPct != null) {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = ((volPct.coerceIn(0, 100) / 100f) * max).toInt()
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            notes.add("Media volume set to $volPct% ($target/$max).")
        }
        if (brightPct != null) {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                val val255 = ((brightPct.coerceIn(5, 100) / 100f) * 255).toInt()
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, val255)
                notes.add("Screen brightness set to $brightPct%.")
            } else {
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                notes.add("WRITE_SETTINGS permission needed for brightness; opened permission screen.")
            }
        }
        if (notes.isEmpty()) notes.add("Pass volumePercent (0-100) or brightnessPercent (5-100).")
        return ToolExecutionResult("volume_brightness", true, true, notes.joinToString("\n"))
    }
}

class ConnectivitySettingsTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "connectivity_settings",
        name = "Wi-Fi & Bluetooth Settings",
        category = "ANDROID_CONTROL",
        description = "Reports Wi-Fi/Bluetooth state and opens Android quick settings panels.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val target = args["target"]?.lowercase() ?: "wifi"
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val intentAction = when (target) {
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "internet", "panel" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS
            else -> Settings.ACTION_WIFI_SETTINGS
        }
        context.startActivity(Intent(intentAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val status = "Wi-Fi enabled=${wifiMgr?.isWifiEnabled}, Bluetooth enabled=${btMgr?.adapter?.isEnabled}. Opened $target settings."
        return ToolExecutionResult("connectivity_settings", true, true, status)
    }
}

class OpenAppTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "open_app",
        name = "Open Installed App",
        category = "ANDROID_CONTROL",
        description = "Finds and launches an installed Android app by name or package ID.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val appQuery = args["appName"].orEmpty().trim()
        if (appQuery.isEmpty()) return ToolExecutionResult("open_app", false, false, "Missing 'appName'.")
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(appQuery)
            ?: pm.getInstalledApplications(0).firstOrNull {
                pm.getApplicationLabel(it).toString().contains(appQuery, ignoreCase = true)
            }?.let { pm.getLaunchIntentForPackage(it.packageName) }

        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            ToolExecutionResult("open_app", true, true, "Launched app matching '$appQuery'.")
        } else {
            ToolExecutionResult("open_app", false, false, "No launchable app found matching '$appQuery'.")
        }
    }
}

class ContactsLookupTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "contacts_lookup",
        name = "Contacts Search",
        category = "PHONE",
        description = "Searches Android Contacts by name when READ_CONTACTS permission is granted.",
        riskLevel = RiskLevel.SAFE,
        requiresPermission = android.Manifest.permission.READ_CONTACTS
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return ToolExecutionResult("contacts_lookup", false, false, "READ_CONTACTS permission is not granted.")
        }
        val query = args["name"].orEmpty().trim()
        val results = mutableListOf<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            null
        )?.use { c ->
            while (c.moveToNext() && results.size < 8) {
                results.add("${c.getString(0)}: ${c.getString(1)}")
            }
        }
        return if (results.isEmpty()) {
            ToolExecutionResult("contacts_lookup", true, true, "No contacts matched '$query'.")
        } else {
            ToolExecutionResult("contacts_lookup", true, true, results.joinToString("\n"))
        }
    }
}

class PhoneCallTool(
    private val context: Context,
    private val security: SecurityApprovalManager
) : FridayTool {
    override val metadata = ToolMetadata(
        id = "place_call",
        name = "Place Phone Call",
        category = "PHONE",
        description = "Places a phone call after explicit user approval.",
        riskLevel = RiskLevel.SENSITIVE,
        requiresPermission = android.Manifest.permission.CALL_PHONE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val number = args["number"].orEmpty().trim()
        if (number.isEmpty()) return ToolExecutionResult("place_call", false, false, "Phone number required.")
        val approved = security.requestApproval(
            title = "Approve Phone Call",
            description = "FRIDAY wants to place a call to $number.",
            actionType = "CALL_PHONE",
            riskLevel = RiskLevel.SENSITIVE,
            targetSummary = number
        )
        if (!approved) return ToolExecutionResult("place_call", false, true, "Call cancelled by user approval gate.")

        val hasDirectCall = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val action = if (hasDirectCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        context.startActivity(Intent(action, Uri.parse("tel:${Uri.encode(number)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ToolExecutionResult("place_call", true, true, if (hasDirectCall) "Calling $number." else "Opened dialer with $number (CALL_PHONE permission not granted).")
    }
}

class SmsTool(
    private val context: Context,
    private val security: SecurityApprovalManager
) : FridayTool {
    override val metadata = ToolMetadata(
        id = "send_sms",
        name = "Send SMS",
        category = "PHONE",
        description = "Sends an SMS after explicit user approval.",
        riskLevel = RiskLevel.SENSITIVE,
        requiresPermission = android.Manifest.permission.SEND_SMS
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val number = args["number"].orEmpty().trim()
        val message = args["message"].orEmpty().trim()
        if (number.isEmpty() || message.isEmpty()) return ToolExecutionResult("send_sms", false, false, "Both 'number' and 'message' required.")
        val approved = security.requestApproval(
            title = "Approve SMS Message",
            description = "Send SMS to $number:\n\"$message\"",
            actionType = "SEND_SMS",
            riskLevel = RiskLevel.SENSITIVE,
            targetSummary = number
        )
        if (!approved) return ToolExecutionResult("send_sms", false, true, "SMS rejected by user approval gate.")

        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return ToolExecutionResult("send_sms", true, true, "Opened SMS composer draft (SEND_SMS permission not granted).")
        }

        val smsMgr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
        smsMgr.sendTextMessage(number, null, message, null, null)
        return ToolExecutionResult("send_sms", true, true, "SMS dispatched to $number.")
    }
}

class WhatsAppDraftTool(
    private val context: Context,
    private val security: SecurityApprovalManager
) : FridayTool {
    override val metadata = ToolMetadata(
        id = "whatsapp_message",
        name = "WhatsApp Draft & Send",
        category = "PHONE",
        description = "Opens WhatsApp with a prefilled message for a phone number after user approval.",
        riskLevel = RiskLevel.SENSITIVE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val phone = args["phone"].orEmpty().replace(Regex("[^0-9+]"), "")
        val message = args["message"].orEmpty().trim()
        if (message.isEmpty()) return ToolExecutionResult("whatsapp_message", false, false, "Message body is required.")
        val approved = security.requestApproval(
            title = "Approve WhatsApp Message",
            description = "Draft WhatsApp message${if (phone.isNotBlank()) " to $phone" else ""}:\n\"$message\"",
            actionType = "WHATSAPP_DRAFT",
            riskLevel = RiskLevel.SENSITIVE,
            targetSummary = phone.ifBlank { "WhatsApp Contact Picker" }
        )
        if (!approved) return ToolExecutionResult("whatsapp_message", false, true, "WhatsApp action denied by user.")

        val url = if (phone.isNotBlank()) {
            "https://wa.me/${phone.removePrefix("+")}?text=${URLEncoder.encode(message, "UTF-8")}"
        } else {
            "https://wa.me/?text=${URLEncoder.encode(message, "UTF-8")}"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ToolExecutionResult("whatsapp_message", true, true, "Opened WhatsApp with prepared message draft.")
    }
}

class ReminderAlarmTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "set_reminder",
        name = "Reminder & Alarm",
        category = "PRODUCTIVITY",
        description = "Schedules a local notification reminder or system alarm.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val title = args["title"]?.takeIf { it.isNotBlank() } ?: "FRIDAY Reminder"
        val minutes = args["inMinutes"]?.toLongOrNull() ?: 10L
        val isAlarm = args["isAlarm"]?.lowercase() == "true"

        if (isAlarm) {
            val hour = args["hour"]?.toIntOrNull()
            val minute = args["minute"]?.toIntOrNull()
            if (hour != null && minute != null) {
                val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, title)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(alarmIntent)
                return ToolExecutionResult("set_reminder", true, true, "Scheduled system alarm for $hour:${minute.toString().padStart(2, '0')} ($title).")
            }
        }

        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("title", title)
            putExtra("body", args["body"] ?: "Scheduled by FRIDAY")
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (triggerAt % Int.MAX_VALUE).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmMgr.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        return ToolExecutionResult("set_reminder", true, true, "Reminder '$title' scheduled for $minutes minute(s) from now.")
    }
}

class TelegramSendTool(
    private val vault: SecureVault,
    private val preferences: FridayPreferences,
    private val security: SecurityApprovalManager,
    private val http: OkHttpClient
) : FridayTool {
    override val metadata = ToolMetadata(
        id = "telegram_bot",
        name = "Telegram Bot Bridge",
        category = "INTEGRATIONS",
        description = "Sends or polls messages via configured Telegram Bot token and Chat ID.",
        riskLevel = RiskLevel.SENSITIVE,
        requiredApiKey = "TELEGRAM_BOT_TOKEN"
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val token = vault.getSecret(SecureVault.SecretKey.TELEGRAM_BOT_TOKEN)
            ?: return@withContext ToolExecutionResult("telegram_bot", false, false, "Telegram Bot Token not configured in Settings.")
        val action = args["action"] ?: "send"
        if (action == "poll") {
            return@withContext runCatching {
                val req = Request.Builder().url("https://api.telegram.org/bot$token/getUpdates?limit=5").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Telegram HTTP ${resp.code}")
                    resp.body?.string().orEmpty().take(1500)
                }
            }.fold(
                onSuccess = { ToolExecutionResult("telegram_bot", true, true, it) },
                onFailure = { ToolExecutionResult("telegram_bot", false, false, "Telegram poll failed: ${it.message}") }
            )
        }

        val chatId = args["chatId"]?.takeIf { it.isNotBlank() } ?: preferences.current().telegramChatId
        val text = args["text"].orEmpty()
        if (chatId.isBlank() || text.isBlank()) {
            return@withContext ToolExecutionResult("telegram_bot", false, false, "Telegram chatId and text are required.")
        }
        val approved = security.requestApproval(
            title = "Approve Telegram Message",
            description = "Send message via Telegram Bot to chat $chatId:\n$text",
            actionType = "TELEGRAM_SEND",
            riskLevel = RiskLevel.SENSITIVE,
            targetSummary = chatId
        )
        if (!approved) return@withContext ToolExecutionResult("telegram_bot", false, true, "Telegram send cancelled.")

        runCatching {
            val payload = JsonObject().apply {
                addProperty("chat_id", chatId)
                addProperty("text", text)
            }.toString()
            val req = Request.Builder()
                .url("https://api.telegram.org/bot$token/sendMessage")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Telegram HTTP ${resp.code}")
                "Telegram message delivered to chat $chatId."
            }
        }.fold(
            onSuccess = { ToolExecutionResult("telegram_bot", true, true, it) },
            onFailure = { ToolExecutionResult("telegram_bot", false, false, "Telegram error: ${it.message}") }
        )
    }
}

class GitHubApiTool(
    private val vault: SecureVault,
    private val security: SecurityApprovalManager,
    private val http: OkHttpClient
) : FridayTool {
    override val metadata = ToolMetadata(
        id = "github_api",
        name = "GitHub Integration",
        category = "INTEGRATIONS",
        description = "Reads GitHub repositories/issues or commits/publishes files with explicit approval.",
        riskLevel = RiskLevel.SENSITIVE,
        requiredApiKey = "GITHUB_TOKEN"
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val token = vault.getSecret(SecureVault.SecretKey.GITHUB_TOKEN)
            ?: return@withContext ToolExecutionResult("github_api", false, false, "GitHub Personal Access Token not configured.")
        val op = args["op"] ?: "list_repos"
        when (op) {
            "list_repos" -> runCatching {
                val req = Request.Builder()
                    .url("https://api.github.com/user/repos?sort=updated&per_page=10")
                    .addHeader("Authorization", "Bearer $token")
                    .addHeader("Accept", "application/vnd.github+json")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("GitHub HTTP ${resp.code}")
                    val arr = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonArray
                    arr.joinToString("\n") {
                        val o = it.asJsonObject
                        "• ${o.get("full_name")?.asString} (${o.get("default_branch")?.asString})"
                    }.ifBlank { "No repositories found." }
                }
            }.fold(
                onSuccess = { ToolExecutionResult("github_api", true, true, it) },
                onFailure = { ToolExecutionResult("github_api", false, false, "GitHub error: ${it.message}") }
            )
            "put_file" -> {
                val repo = args["repo"].orEmpty() // owner/repo
                val path = args["path"].orEmpty()
                val content = args["content"].orEmpty()
                val message = args["message"] ?: "Update via FRIDAY OS"
                if (repo.isBlank() || path.isBlank()) {
                    return@withContext ToolExecutionResult("github_api", false, false, "Both 'repo' (owner/name) and 'path' required.")
                }
                val approved = security.requestApproval(
                    title = "Approve GitHub Commit",
                    description = "Commit and push file '$path' to repository '$repo'?",
                    actionType = "GITHUB_PUSH",
                    riskLevel = RiskLevel.IRREVERSIBLE,
                    targetSummary = "$repo/$path"
                )
                if (!approved) return@withContext ToolExecutionResult("github_api", false, true, "GitHub push cancelled by user.")

                runCatching {
                    val b64 = android.util.Base64.encodeToString(content.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                    val existingSha = runCatching {
                        val getReq = Request.Builder()
                            .url("https://api.github.com/repos/$repo/contents/$path")
                            .addHeader("Authorization", "Bearer $token")
                            .build()
                        http.newCall(getReq).execute().use { r ->
                            if (r.isSuccessful) JsonParser.parseString(r.body?.string().orEmpty()).asJsonObject.get("sha")?.asString else null
                        }
                    }.getOrNull()

                    val payload = JsonObject().apply {
                        addProperty("message", message)
                        addProperty("content", b64)
                        if (existingSha != null) addProperty("sha", existingSha)
                    }.toString()
                    val putReq = Request.Builder()
                        .url("https://api.github.com/repos/$repo/contents/$path")
                        .addHeader("Authorization", "Bearer $token")
                        .addHeader("Accept", "application/vnd.github+json")
                        .put(payload.toRequestBody("application/json".toMediaType()))
                        .build()
                    http.newCall(putReq).execute().use { r ->
                        if (!r.isSuccessful) error("GitHub PUT HTTP ${r.code}: ${r.body?.string()?.take(200)}")
                        "Committed '$path' to $repo."
                    }
                }.fold(
                    onSuccess = { ToolExecutionResult("github_api", true, true, it) },
                    onFailure = { ToolExecutionResult("github_api", false, false, "GitHub push failed: ${it.message}") }
                )
            }
            else -> ToolExecutionResult("github_api", false, false, "Unsupported GitHub op '$op'.")
        }
    }
}

class ImageGenTool(
    private val vault: SecureVault,
    private val security: SecurityApprovalManager,
    private val http: OkHttpClient
) : FridayTool {
    override val metadata = ToolMetadata(
        id = "image_generate",
        name = "AI Image & Graphic Generator",
        category = "CREATOR",
        description = "Generates PNG artwork/thumbnails via OpenAI-compatible Images API or Pollinations endpoint.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val prompt = args["prompt"].orEmpty().trim()
        if (prompt.isEmpty()) return@withContext ToolExecutionResult("image_generate", false, false, "Image prompt is required.")
        val outFile = File(security.mediaRoot(), "img_${System.currentTimeMillis()}.png")

        val apiKey = vault.getSecret(SecureVault.SecretKey.IMAGE_GEN_KEY)
        if (!apiKey.isNullOrBlank()) {
            val openAiImg = runCatching {
                val payload = JsonObject().apply {
                    addProperty("model", "gpt-image-1")
                    addProperty("prompt", prompt)
                    addProperty("size", "1024x1024")
                }.toString()
                val req = Request.Builder()
                    .url("https://api.openai.com/v1/images/generations")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Image API HTTP ${resp.code}")
                    val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    val b64 = json.getAsJsonArray("data")?.firstOrNull()?.asJsonObject?.get("b64_json")?.asString
                        ?: error("No b64_json image returned")
                    outFile.writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
                    outFile.absolutePath
                }
            }
            if (openAiImg.isSuccess) {
                return@withContext ToolExecutionResult(
                    "image_generate",
                    true,
                    true,
                    "Generated AI image saved at ${outFile.name}",
                    mapOf("imagePath" to outFile.absolutePath)
                )
            }
        }

        runCatching {
            val url = "https://image.pollinations.ai/prompt/${URLEncoder.encode(prompt, "UTF-8")}?width=768&height=768&nologo=true"
            http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) error("Pollinations HTTP ${resp.code}")
                val bytes = resp.body?.bytes() ?: error("Empty image bytes")
                outFile.writeBytes(bytes)
                outFile.absolutePath
            }
        }.fold(
            onSuccess = { path ->
                ToolExecutionResult("image_generate", true, true, "Generated image saved to $path", mapOf("imagePath" to path))
            },
            onFailure = {
                ToolExecutionResult("image_generate", false, false, "Image generation failed: ${it.message}")
            }
        )
    }
}

class Model3DGeneratorTool(private val fileOps: FileOperations) : FridayTool {
    override val metadata = ToolMetadata(
        id = "generate_3d_scene",
        name = "3D Model & Scene Generator",
        category = "CREATOR",
        description = "Generates Wavefront .OBJ geometry and interactive WebGL 3D scene HTML.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult {
        val shape = (args["shape"] ?: "prism").lowercase()
        val colorHex = args["color"] ?: "#00E5FF"
        val dir = fileOps.createProjectDir("scene3d_${System.currentTimeMillis() % 10000}")
        val objContent = """
            # FRIDAY 3D Studio Export ($shape)
            o FridayMesh
            v -1.0 -1.0  1.0
            v  1.0 -1.0  1.0
            v  1.0  1.0  1.0
            v -1.0  1.0  1.0
            v -1.0 -1.0 -1.0
            v  1.0 -1.0 -1.0
            v  1.0  1.0 -1.0
            v -1.0  1.0 -1.0
            f 1 2 3 4
            f 5 8 7 6
            f 1 5 6 2
            f 2 6 7 3
            f 3 7 8 4
            f 5 1 4 8
        """.trimIndent()
        fileOps.writeProjectFile(dir, "model.obj", objContent)
        val htmlScene = buildInteractive3DHtml(shape, colorHex)
        val htmlFile = fileOps.writeProjectFile(dir, "scene.html", htmlScene).getOrNull()
        return ToolExecutionResult(
            "generate_3d_scene",
            true,
            true,
            "Created 3D OBJ + interactive WebGL scene in ${dir.name}.",
            mapOf("htmlPath" to (htmlFile?.absolutePath.orEmpty()), "projectDir" to dir.absolutePath)
        )
    }

    companion object {
        fun buildInteractive3DHtml(shape: String, colorHex: String): String = """
            <!DOCTYPE html>
            <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>body{margin:0;background:#040711;overflow:hidden;color:#00E5FF;font-family:sans-serif}
            #hud{position:fixed;top:12px;left:12px;font-size:12px;background:rgba(10,17,36,.75);padding:8px 12px;border:1px solid #00E5FF44;border-radius:10px}</style>
            </head><body>
            <div id="hud">FRIDAY 3D ENGINE • $shape • Touch drag to rotate</div>
            <canvas id="c"></canvas>
            <script>
            const c=document.getElementById('c'),x=c.getContext('2d');
            function rs(){c.width=innerWidth;c.height=innerHeight}rs();onresize=rs;
            let rx=0.5,ry=0.6,drag=false,lx=0,ly=0;
            c.onpointerdown=e=>{drag=true;lx=e.clientX;ly=e.clientY};
            c.onpointerup=()=>drag=false;
            c.onpointermove=e=>{if(!drag)return;ry+=(e.clientX-lx)*0.01;rx+=(e.clientY-ly)*0.01;lx=e.clientX;ly=e.clientY};
            const pts=[[-1,-1,-1],[1,-1,-1],[1,1,-1],[-1,1,-1],[-1,-1,1],[1,-1,1],[1,1,1],[-1,1,1]];
            const edges=[[0,1],[1,2],[2,3],[3,0],[4,5],[5,6],[6,7],[7,4],[0,4],[1,5],[2,6],[3,7]];
            function proj(p){
              let[px,py,pz]=p;
              let y1=py*Math.cos(rx)-pz*Math.sin(rx),z1=py*Math.sin(rx)+pz*Math.cos(rx);
              let x2=px*Math.cos(ry)+z1*Math.sin(ry),z2=-px*Math.sin(ry)+z1*Math.cos(ry);
              let s=260/(z2+4.2);return[c.width/2+x2*s,c.height/2+y1*s];
            }
            (function loop(){
              if(!drag)ry+=0.012;
              x.fillStyle='#040711';x.fillRect(0,0,c.width,c.height);
              x.strokeStyle='$colorHex';x.lineWidth=2.5;
              const p2=pts.map(proj);
              edges.forEach(([a,b])=>{x.beginPath();x.moveTo(p2[a][0],p2[a][1]);x.lineTo(p2[b][0],p2[b][1]);x.stroke()});
              requestAnimationFrame(loop);
            })();
            </script></body></html>
        """.trimIndent()
    }
}

class MusicSearchTool(private val context: Context) : FridayTool {
    override val metadata = ToolMetadata(
        id = "music_search",
        name = "Local Music & Audio Search",
        category = "MEDIA",
        description = "Searches local audio tracks on the device via Android MediaStore.",
        riskLevel = RiskLevel.SAFE
    )

    override suspend fun execute(args: Map<String, String>): ToolExecutionResult = withContext(Dispatchers.IO) {
        val query = args["query"].orEmpty().trim()
        val tracks = mutableListOf<String>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DATA),
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { c ->
                while (c.moveToNext() && tracks.size < 15) {
                    val title = c.getString(0) ?: "Unknown"
                    val artist = c.getString(1) ?: "Unknown"
                    val path = c.getString(2) ?: ""
                    if (query.isEmpty() || title.contains(query, true) || artist.contains(query, true)) {
                        tracks.add("$title — $artist [$path]")
                    }
                }
            }
        }
        if (tracks.isEmpty()) {
            ToolExecutionResult("music_search", true, true, "No local music tracks matched '$query' (check Media/Audio permission).")
        } else {
            ToolExecutionResult("music_search", true, true, tracks.joinToString("\n"))
        }
    }
}
