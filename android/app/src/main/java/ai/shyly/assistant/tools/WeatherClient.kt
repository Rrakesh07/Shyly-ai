package ai.shyly.assistant.tools

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal interface WeatherClient {
    data class DailyForecast(
        val date: String,
        val temperatureMaxC: Double?,
        val temperatureMinC: Double?,
        val conditions: String,
        val precipitationProbabilityMaxPercent: Int?,
    )

    data class WeatherReport(
        val location: String,
        val temperatureC: Double?,
        val feelsLikeC: Double?,
        val conditions: String,
        val humidityPercent: Int?,
        val windSpeedKmh: Double?,
        val observedAt: String,
        val timezone: String,
        val units: String,
        val dailyForecast: List<DailyForecast> = emptyList(),
        val source: String = "Open-Meteo",
    )

    fun getWeather(city: String, forecastDays: Int = 0): Result<WeatherReport>
}

/** Real Open-Meteo implementation (keyless). Network calls; do not use on main thread. */
internal class OpenMeteoWeatherClient(
    private val baseGeocodingUrl: String = DEFAULT_GEOCODING_URL,
    private val baseForecastUrl: String = DEFAULT_FORECAST_URL,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .retryOnConnectionFailure(false)
        .callTimeout(15, TimeUnit.SECONDS)
        .build(),
) : WeatherClient {

    override fun getWeather(city: String, forecastDays: Int): Result<WeatherClient.WeatherReport> = runCatching {
        val days = forecastDays.coerceIn(0, MAX_FORECAST_DAYS)
        val geoUrl = "$baseGeocodingUrl?name=" +
            java.net.URLEncoder.encode(city, Charsets.UTF_8.name()) +
            "&count=1&language=en&format=json"
        val geoBody = httpGet(geoUrl)
        val geoJson = JSONObject(geoBody)
        val results = geoJson.optJSONArray("results")
            ?: throw IllegalArgumentException("Location not found: $city")
        if (results.length() == 0) throw IllegalArgumentException("Location not found: $city")
        val place = results.getJSONObject(0)
        val name = place.optString("name").trim().ifBlank { city }
        val country = place.optString("country").trim()
        val admin1 = place.optString("admin1").trim()
        val lat = place.optDouble("latitude", Double.NaN)
        val lon = place.optDouble("longitude", Double.NaN)
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            throw IllegalArgumentException("Invalid location coordinates.")
        }

        val forecastUrl = buildString {
            append(baseForecastUrl)
            append("?latitude=").append(lat)
            append("&longitude=").append(lon)
            append("&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code")
            append("&timezone=auto")
            if (days > 0) {
                append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                append("&forecast_days=").append(days)
            }
        }
        val weatherBody = httpGet(forecastUrl)
        val weatherJson = JSONObject(weatherBody)

        val current = weatherJson.optJSONObject("current")
            ?: throw IllegalStateException("Weather response missing current conditions.")
        val currentUnits = weatherJson.optJSONObject("current_units")
        val tempUnit = currentUnits?.optString("temperature_2m")?.trim().orEmpty().ifBlank { "°C" }
        val windUnit = currentUnits?.optString("wind_speed_10m")?.trim().orEmpty().ifBlank { "km/h" }
        validateUnits(tempUnit, windUnit)

        val temp = finiteOrNull(current.optDouble("temperature_2m"))
        val feels = finiteOrNull(current.optDouble("apparent_temperature"))
        val humidity = parseHumidity(current)
        val wind = finiteOrNull(current.optDouble("wind_speed_10m"))
        val code = parseWeatherCode(current.opt("weather_code"))
        val observedAt = current.optString("time").trim()
        val timezone = weatherJson.optString("timezone").trim()
        if (observedAt.isBlank()) throw IllegalStateException("Weather response missing observation time.")
        if (timezone.isBlank()) throw IllegalStateException("Weather response missing timezone.")
        // Basic timestamp sanity: ISO-like date/time from Open-Meteo.
        if (!OBSERVED_AT_PATTERN.matches(observedAt)) {
            throw IllegalStateException("Weather response has invalid observation time.")
        }

        val locationLabel = listOf(name, admin1, country)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")

        val daily = if (days > 0) parseDaily(weatherJson, days) else emptyList()

        WeatherClient.WeatherReport(
            location = locationLabel.ifBlank { name },
            temperatureC = temp,
            feelsLikeC = feels,
            conditions = weatherCodeToText(code),
            humidityPercent = humidity,
            windSpeedKmh = wind,
            observedAt = observedAt,
            timezone = timezone,
            units = "temperature $tempUnit, wind $windUnit",
            dailyForecast = daily,
        )
    }

    private fun httpGet(url: String): String {
        val req = Request.Builder().url(url).get().header("Accept", "application/json").build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string()?.trim().orEmpty()
            if (!resp.isSuccessful) {
                // Do not surface body; map status safely.
                throw IllegalStateException(httpError(resp.code))
            }
            if (body.isBlank()) throw IllegalStateException("Empty weather response.")
            if (body.length > MAX_BODY_CHARS) throw IllegalStateException("Weather response too large.")
            return body
        }
    }

    companion object {
        const val DEFAULT_GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"
        const val DEFAULT_FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
        const val MAX_BODY_CHARS = 100_000
        const val MAX_FORECAST_DAYS = 3
        private val OBSERVED_AT_PATTERN = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}""")
        private val DATE_PATTERN = Regex("""\d{4}-\d{2}-\d{2}""")

        fun weatherCodeToText(code: Int?): String = when (code) {
            0 -> "Clear sky"
            1 -> "Mainly clear"
            2 -> "Partly cloudy"
            3 -> "Overcast"
            45, 48 -> "Fog"
            51, 53, 55 -> "Drizzle"
            56, 57 -> "Freezing drizzle"
            61, 63, 65 -> "Rain"
            66, 67 -> "Freezing rain"
            71, 73, 75 -> "Snow"
            77 -> "Snow grains"
            80, 81, 82 -> "Rain showers"
            85, 86 -> "Snow showers"
            95 -> "Thunderstorm"
            96, 99 -> "Thunderstorm with hail"
            null -> "Unknown conditions"
            else -> "Unknown conditions"
        }

        internal fun finiteOrNull(value: Double): Double? = value.takeIf { it.isFinite() }

        internal fun parseWeatherCode(value: Any?): Int? = when (value) {
            is Number -> {
                val d = value.toDouble()
                if (!d.isFinite() || d % 1.0 != 0.0) null else d.toInt()
            }
            is String -> value.trim().toIntOrNull()
            else -> null
        }

        internal fun parseHumidity(current: JSONObject): Int? {
            if (!current.has("relative_humidity_2m") || current.isNull("relative_humidity_2m")) return null
            val raw = current.opt("relative_humidity_2m")
            val value = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.trim().toDoubleOrNull() ?: return null
                else -> return null
            }
            if (!value.isFinite()) return null
            val intValue = value.toInt()
            return intValue.takeIf { it in 0..100 }
        }

        internal fun validateUnits(tempUnit: String, windUnit: String) {
            val t = tempUnit.trim()
            val w = windUnit.trim()
            val tempOk = t == "°C" || t.equals("C", ignoreCase = true) || t.contains("C")
            val windOk = w.contains("km/h", ignoreCase = true) || w.contains("kmh", ignoreCase = true)
            if (!tempOk || !windOk) {
                throw IllegalStateException("Weather response has unsupported units.")
            }
        }

        internal fun parseDaily(weatherJson: JSONObject, requestedDays: Int): List<WeatherClient.DailyForecast> {
            val daily = weatherJson.optJSONObject("daily")
                ?: throw IllegalStateException("Weather response missing forecast data.")
            val times = daily.optJSONArray("time") ?: throw IllegalStateException("Weather response missing forecast dates.")
            val maxes = daily.optJSONArray("temperature_2m_max")
            val mins = daily.optJSONArray("temperature_2m_min")
            val codes = daily.optJSONArray("weather_code")
            val precip = daily.optJSONArray("precipitation_probability_max")
            if (times.length() == 0) throw IllegalStateException("Weather response missing forecast dates.")

            val count = minOf(times.length(), requestedDays)
            val out = ArrayList<WeatherClient.DailyForecast>(count)
            for (i in 0 until count) {
                val date = times.optString(i).trim()
                if (!DATE_PATTERN.matches(date)) {
                    throw IllegalStateException("Weather response has invalid forecast date.")
                }
                val max = maxes?.optDouble(i, Double.NaN)?.let { finiteOrNull(it) }
                val min = mins?.optDouble(i, Double.NaN)?.let { finiteOrNull(it) }
                val code = codes?.let { parseWeatherCode(it.opt(i)) }
                val pop = precip?.opt(i)?.let { raw ->
                    when (raw) {
                        is Number -> raw.toInt().takeIf { v -> v in 0..100 }
                        is String -> raw.trim().toIntOrNull()?.takeIf { v -> v in 0..100 }
                        else -> null
                    }
                }
                out += WeatherClient.DailyForecast(
                    date = date,
                    temperatureMaxC = max,
                    temperatureMinC = min,
                    conditions = weatherCodeToText(code),
                    precipitationProbabilityMaxPercent = pop,
                )
            }
            if (out.isEmpty()) throw IllegalStateException("Weather response missing forecast data.")
            return out
        }

        private fun httpError(code: Int): String = when (code) {
            400 -> "Weather request was invalid."
            404 -> "Location not found."
            408 -> "Weather request timed out."
            429 -> "Weather service is temporarily unavailable."
            in 500..599 -> "Weather service is temporarily unavailable."
            else -> "Weather provider error."
        }
    }
}
