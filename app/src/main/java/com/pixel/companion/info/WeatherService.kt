package com.pixel.companion.info

import com.pixel.companion.core.DailyForecast
import com.pixel.companion.core.NetworkMonitor
import com.pixel.companion.core.WeatherData
import com.pixel.companion.security.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import kotlin.math.roundToInt

data class GeocodingPlace(
    val name: String,
    val country: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * Fetches live weather and daily forecasts via Open-Meteo (free, no API key required)
 * and caches the latest reading locally for graceful offline display.
 */
class WeatherService(
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _weather = MutableStateFlow<WeatherData?>(loadCachedWeather())
    val weather: StateFlow<WeatherData?> = _weather.asStateFlow()

    suspend fun refreshConfiguredWeather(): Result<WeatherData> {
        val s = settingsRepository.current
        return fetchWeather(s.weatherLocationName, s.weatherLatitude, s.weatherLongitude)
    }

    suspend fun fetchWeatherForCity(cityQuery: String): Result<WeatherData> = withContext(Dispatchers.IO) {
        if (!networkMonitor.checkCurrentConnectivity()) {
            val cached = _weather.value
            return@withContext if (cached != null) {
                Result.success(cached.copy(isCached = true))
            } else {
                Result.failure(IllegalStateException("Internet unavailable for weather lookup"))
            }
        }
        val placeResult = searchCity(cityQuery)
        val place = placeResult.getOrNull()?.firstOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException("Could not find location \"$cityQuery\"")
            )
        fetchWeather(place.name, place.latitude, place.longitude)
    }

    suspend fun searchCity(query: String): Result<List<GeocodingPlace>> = withContext(Dispatchers.IO) {
        if (!networkMonitor.checkCurrentConnectivity()) {
            return@withContext Result.failure(IllegalStateException("Offline"))
        }
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=en&format=json"
            val req = Request.Builder().url(url).build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                val raw = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(raw).jsonObject
                val arr = root["results"]?.jsonArray ?: return@withContext Result.success(emptyList())
                val places = arr.map { elem ->
                    val obj = elem.jsonObject
                    GeocodingPlace(
                        name = obj["name"]?.jsonPrimitive?.content.orEmpty(),
                        country = obj["country"]?.jsonPrimitive?.content.orEmpty(),
                        latitude = obj["latitude"]?.jsonPrimitive?.double ?: 0.0,
                        longitude = obj["longitude"]?.jsonPrimitive?.double ?: 0.0
                    )
                }
                Result.success(places)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchWeather(cityName: String, lat: Double, lon: Double): Result<WeatherData> =
        withContext(Dispatchers.IO) {
            if (!networkMonitor.checkCurrentConnectivity()) {
                val cached = _weather.value
                return@withContext if (cached != null) {
                    val offlineCopy = cached.copy(isCached = true)
                    _weather.value = offlineCopy
                    Result.success(offlineCopy)
                } else {
                    Result.failure(IllegalStateException("No internet connection for live weather"))
                }
            }

            try {
                val url = "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation_probability,weather_code,wind_speed_10m,is_day" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=3"

                val req = Request.Builder().url(url).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("Weather HTTP ${resp.code}"))
                    }
                    val raw = resp.body?.string().orEmpty()
                    val root = json.parseToJsonElement(raw).jsonObject
                    val current = root["current"]?.jsonObject
                        ?: return@withContext Result.failure(IllegalStateException("Malformed weather response"))

                    val code = current["weather_code"]?.jsonPrimitive?.int ?: 0
                    val dailyObj = root["daily"]?.jsonObject
                    val dates = dailyObj?.get("time")?.jsonArray.orEmpty()
                    val codes = dailyObj?.get("weather_code")?.jsonArray.orEmpty()
                    val maxs = dailyObj?.get("temperature_2m_max")?.jsonArray.orEmpty()
                    val mins = dailyObj?.get("temperature_2m_min")?.jsonArray.orEmpty()
                    val rains = dailyObj?.get("precipitation_probability_max")?.jsonArray.orEmpty()

                    val forecasts = dates.indices.map { i ->
                        val dCode = codes.getOrNull(i)?.jsonPrimitive?.int ?: 0
                        DailyForecast(
                            date = dates[i].jsonPrimitive.content,
                            weatherCode = dCode,
                            conditionText = wmoCodeToCondition(dCode),
                            tempMaxC = maxs.getOrNull(i)?.jsonPrimitive?.double ?: 0.0,
                            tempMinC = mins.getOrNull(i)?.jsonPrimitive?.double ?: 0.0,
                            rainProbabilityMax = rains.getOrNull(i)?.jsonPrimitive?.int ?: 0
                        )
                    }

                    val data = WeatherData(
                        city = cityName,
                        latitude = lat,
                        longitude = lon,
                        temperatureC = current["temperature_2m"]?.jsonPrimitive?.double ?: 0.0,
                        apparentTempC = current["apparent_temperature"]?.jsonPrimitive?.double ?: 0.0,
                        humidityPercent = current["relative_humidity_2m"]?.jsonPrimitive?.int ?: 0,
                        windSpeedKmh = current["wind_speed_10m"]?.jsonPrimitive?.double ?: 0.0,
                        rainProbability = current["precipitation_probability"]?.jsonPrimitive?.int ?: 0,
                        weatherCode = code,
                        conditionText = wmoCodeToCondition(code),
                        isDay = (current["is_day"]?.jsonPrimitive?.int ?: 1) == 1,
                        dailyForecast = forecasts,
                        updatedAtMillis = System.currentTimeMillis(),
                        isCached = false
                    )

                    _weather.value = data
                    settingsRepository.saveCachedWeatherJson(json.encodeToString(data))
                    Result.success(data)
                }
            } catch (e: Exception) {
                val cached = _weather.value
                if (cached != null) {
                    val offlineCopy = cached.copy(isCached = true)
                    _weather.value = offlineCopy
                    Result.success(offlineCopy)
                } else {
                    Result.failure(e)
                }
            }
        }

    fun formatTemperature(tempC: Double, useFahrenheit: Boolean): String {
        return if (useFahrenheit) {
            "${(tempC * 9.0 / 5.0 + 32.0).roundToInt()}°F"
        } else {
            "${tempC.roundToInt()}°C"
        }
    }

    fun formatSummaryForPrompt(data: WeatherData, useFahrenheit: Boolean): String {
        val temp = formatTemperature(data.temperatureC, useFahrenheit)
        val feels = formatTemperature(data.apparentTempC, useFahrenheit)
        val todayForecast = data.dailyForecast.firstOrNull()?.let {
            val hi = formatTemperature(it.tempMaxC, useFahrenheit)
            val lo = formatTemperature(it.tempMinC, useFahrenheit)
            " High $hi, Low $lo."
        }.orEmpty()
        val cacheNote = if (data.isCached) " (cached offline data)" else ""
        return "Weather in ${data.city}$cacheNote: $temp (feels like $feels), ${data.conditionText}, " +
            "humidity ${data.humidityPercent}%, wind ${data.windSpeedKmh.roundToInt()} km/h, " +
            "rain chance ${data.rainProbability}%.$todayForecast"
    }

    private fun loadCachedWeather(): WeatherData? {
        val raw = settingsRepository.getCachedWeatherJson() ?: return null
        return try {
            json.decodeFromString<WeatherData>(raw).copy(isCached = true)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun wmoCodeToCondition(code: Int): String = when (code) {
            0 -> "Clear sky"
            1 -> "Mainly clear"
            2 -> "Partly cloudy"
            3 -> "Overcast"
            45, 48 -> "Foggy"
            51, 53, 55 -> "Drizzle"
            61, 63, 65 -> "Rain"
            66, 67 -> "Freezing rain"
            71, 73, 75, 77 -> "Snow"
            80, 81, 82 -> "Rain showers"
            85, 86 -> "Snow showers"
            95, 96, 99 -> "Thunderstorm"
            else -> "Cloudy"
        }
    }
}
