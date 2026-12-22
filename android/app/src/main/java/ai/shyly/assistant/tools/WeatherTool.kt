package ai.shyly.assistant.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class WeatherTool(private val client: WeatherClient) : AssistantTool {
    override val name = "get_weather"
    override val purpose = "Get current weather and optional short forecast for a city"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "city",
                description = "City name to get weather for (for example Kathmandu)",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 100,
            ),
            ToolParameter(
                name = "forecastDays",
                description = "Number of forecast days to include (0 for current only, 1-3 for a short forecast)",
                type = ToolValueType.INTEGER,
                required = false,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val city = args.text("city")?.trim().orEmpty()
        if (city.isBlank()) return ToolResult.Failure("City name cannot be empty.")
        if (city.length > 100) return ToolResult.Failure("City name is too long.")
        if (city.any { it == '\u0000' || (it.isISOControl() && it != ' ') }) {
            return ToolResult.Failure("City name contains unsupported characters.")
        }

        val forecastDaysValue = args.integer("forecastDays") ?: 0L
        if (forecastDaysValue !in 0L..MAX_FORECAST_DAYS.toLong()) {
            return ToolResult.Failure("forecastDays must be between 0 and $MAX_FORECAST_DAYS.")
        }
        val forecastDays = forecastDaysValue.toInt()

        val result = withContext(Dispatchers.IO) { client.getWeather(city, forecastDays) }
        val report = result.getOrElse { err ->
            val msg = err.message?.take(200).orEmpty()
            return ToolResult.Failure(
                when {
                    msg.contains("not found", ignoreCase = true) -> "Location not found: $city."
                    msg.contains("timeout", ignoreCase = true) || msg.contains("timed out", ignoreCase = true) -> "Weather request timed out."
                    msg.contains("invalid", ignoreCase = true) && msg.contains("location", ignoreCase = true) -> "Location not found: $city."
                    msg.contains("temporarily unavailable", ignoreCase = true) -> "Weather service is temporarily unavailable."
                    msg.contains("unsupported units", ignoreCase = true) -> "Weather data was not in expected units."
                    msg.contains("missing", ignoreCase = true) || msg.contains("invalid", ignoreCase = true) -> "Weather data was incomplete."
                    else -> "Could not get weather right now."
                }
            )
        }

        val summary = buildString {
            append("Weather for ${report.location}: ")
            append(report.conditions)
            report.temperatureC?.let { append(", temperature ${formatTemp(it)}") }
            report.feelsLikeC?.let { append(", feels like ${formatTemp(it)}") }
            report.humidityPercent?.let { append(", humidity ${it}%") }
            report.windSpeedKmh?.let { append(", wind ${formatWind(it)}") }
            append(". Observed at ${report.observedAt}")
            if (report.timezone.isNotBlank()) append(" (${report.timezone})")
            append(". Units: ${report.units}. Source: ${report.source}.")
            if (report.dailyForecast.isNotEmpty()) {
                append(" Forecast:")
                report.dailyForecast.forEach { day ->
                    append(" [${day.date}: ${day.conditions}")
                    day.temperatureMinC?.let { append(", min ${formatTemp(it)}") }
                    day.temperatureMaxC?.let { append(", max ${formatTemp(it)}") }
                    day.precipitationProbabilityMaxPercent?.let { append(", precip ${it}%") }
                    append("]")
                }
            }
        }
        return ToolResult.Success(summary.take(ToolSchema.MAX_RESULT_CHARS))
    }

    companion object {
        const val MAX_FORECAST_DAYS = 3

        internal fun formatTemp(value: Double): String = "${"%.1f".format(value)}°C"
        internal fun formatWind(value: Double): String = "${"%.1f".format(value)} km/h"
    }
}
