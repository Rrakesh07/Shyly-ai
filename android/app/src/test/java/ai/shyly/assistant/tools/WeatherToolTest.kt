package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherToolTest {

    @Test
    fun toolNameAndSchemaAreRegistered() {
        val registry = ToolRegistry.production(fakeDeps())
        assertTrue(registry.isAvailable("get_weather"))
        assertTrue(TOOL_NAME_PATTERN.matches("get_weather"))
    }

    @Test
    fun doesNotRequireConfirmation() {
        val tool = WeatherTool(FakeWeatherClient())
        assertEquals(ConfirmationRequirement.NONE, tool.confirmation)
        assertTrue(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun validCityReturnsStructuredSummary() = runBlocking {
        val client = FakeWeatherClient(Result.success(sampleReport()))
        val tool = WeatherTool(client)
        val result = tool.execute(ToolArguments(mapOf("city" to ToolValue.Text("Kathmandu"))))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("Kathmandu, Nepal"))
        assertTrue(msg.contains("Partly cloudy"))
        assertTrue(msg.contains("22.4"))
        assertTrue(msg.contains("humidity 55%"))
        assertTrue(msg.contains("wind 6.2 km/h"))
        assertTrue(msg.contains("Open-Meteo"))
        assertTrue(msg.contains("2026-05-15T10:00"))
        assertEquals(listOf("Kathmandu"), client.cities)
        assertEquals(0, client.calls.single().forecastDays)
    }

    @Test
    fun forecastRequestIncludesDailySummary() = runBlocking {
        val report = sampleReport().copy(
            dailyForecast = listOf(
                WeatherClient.DailyForecast("2026-05-15", 24.0, 16.0, "Rain", 60),
                WeatherClient.DailyForecast("2026-05-16", 25.0, 17.0, "Mainly clear", 10),
            )
        )
        val client = FakeWeatherClient(Result.success(report))
        val tool = WeatherTool(client)
        val result = tool.execute(ToolArguments(mapOf(
            "city" to ToolValue.Text("Kathmandu"),
            "forecastDays" to ToolValue.Whole(2),
        )))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("Forecast:"))
        assertTrue(msg.contains("2026-05-15"))
        assertTrue(msg.contains("Rain"))
        assertTrue(msg.contains("precip 60%"))
        assertEquals(2, client.calls.single().forecastDays)
    }

    @Test
    fun invalidForecastDaysRejected() = runBlocking {
        val tool = WeatherTool(FakeWeatherClient())
        val result = tool.execute(ToolArguments(mapOf(
            "city" to ToolValue.Text("Kathmandu"),
            "forecastDays" to ToolValue.Whole(5),
        )))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("forecastDays"))
    }

    @Test
    fun oversizedForecastDaysLongRejectedWithoutNarrowingOverflow() = runBlocking {
        val client = FakeWeatherClient(Result.success(sampleReport()))
        val tool = WeatherTool(client)
        // 2^32 would narrow to 0 if converted before range validation.
        val result = tool.execute(ToolArguments(mapOf(
            "city" to ToolValue.Text("Kathmandu"),
            "forecastDays" to ToolValue.Whole(4_294_967_296L),
        )))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("forecastDays"))
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun emptyCityRejected() = runBlocking {
        val tool = WeatherTool(FakeWeatherClient())
        val result = tool.execute(ToolArguments(mapOf("city" to ToolValue.Text("  "))))
        assertTrue(result is ToolResult.Failure)
    }

    @Test
    fun unknownLocationMapsToFriendlyFailure() = runBlocking {
        val tool = WeatherTool(FakeWeatherClient(Result.failure(IllegalArgumentException("Location not found: Nowhereville"))))
        val result = tool.execute(ToolArguments(mapOf("city" to ToolValue.Text("Nowhereville"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("Location not found"))
    }

    @Test
    fun timeoutMapsToFriendlyFailure() = runBlocking {
        val tool = WeatherTool(FakeWeatherClient(Result.failure(RuntimeException("timeout"))))
        val result = tool.execute(ToolArguments(mapOf("city" to ToolValue.Text("Kathmandu"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("timed out"))
    }

    @Test
    fun incompleteDataMapsToFriendlyFailure() = runBlocking {
        val tool = WeatherTool(FakeWeatherClient(Result.failure(IllegalStateException("Weather response missing observation time."))))
        val result = tool.execute(ToolArguments(mapOf("city" to ToolValue.Text("Kathmandu"))))
        assertTrue(result is ToolResult.Failure)
        val msg = (result as ToolResult.Failure).message
        assertTrue(msg.contains("incomplete") || msg.contains("Could not get weather"))
    }

    @Test
    fun weatherCodeMapping() {
        assertEquals("Clear sky", OpenMeteoWeatherClient.weatherCodeToText(0))
        assertEquals("Partly cloudy", OpenMeteoWeatherClient.weatherCodeToText(2))
        assertEquals("Rain", OpenMeteoWeatherClient.weatherCodeToText(63))
        assertEquals("Thunderstorm", OpenMeteoWeatherClient.weatherCodeToText(95))
        assertEquals("Unknown conditions", OpenMeteoWeatherClient.weatherCodeToText(999))
        assertEquals("Unknown conditions", OpenMeteoWeatherClient.weatherCodeToText(null))
    }

    @Test
    fun realClientParsesCurrentWeatherFixture() = runBlocking {
        fixtureServer(
            geocodeBody = """{"results":[{"name":"Kathmandu","country":"Nepal","admin1":"Bagmati","latitude":27.7,"longitude":85.3}]}""",
            forecastBody = """
                {"current":{"time":"2026-05-15T10:00","temperature_2m":22.4,"apparent_temperature":21.0,"relative_humidity_2m":55,"wind_speed_10m":6.2,"weather_code":2},
                 "current_units":{"temperature_2m":"°C","wind_speed_10m":"km/h"},
                 "timezone":"Asia/Kathmandu"}
            """.trimIndent(),
        ).use { server ->
            val client = OpenMeteoWeatherClient(
                baseGeocodingUrl = "http://127.0.0.1:${server.port}/geo",
                baseForecastUrl = "http://127.0.0.1:${server.port}/forecast",
            )
            val report = client.getWeather("Kathmandu", 0).getOrThrow()
            assertEquals("Kathmandu, Bagmati, Nepal", report.location)
            assertEquals(22.4, report.temperatureC!!, 0.001)
            assertEquals("Partly cloudy", report.conditions)
            assertEquals(55, report.humidityPercent)
            assertEquals("2026-05-15T10:00", report.observedAt)
            assertEquals("Asia/Kathmandu", report.timezone)
            assertTrue(report.dailyForecast.isEmpty())
        }
    }

    @Test
    fun realClientParsesForecastFixture() = runBlocking {
        fixtureServer(
            geocodeBody = """{"results":[{"name":"Kathmandu","country":"Nepal","latitude":27.7,"longitude":85.3}]}""",
            forecastBody = """
                {"current":{"time":"2026-05-15T10:00","temperature_2m":22.4,"apparent_temperature":21.0,"relative_humidity_2m":55,"wind_speed_10m":6.2,"weather_code":2},
                 "current_units":{"temperature_2m":"°C","wind_speed_10m":"km/h"},
                 "timezone":"Asia/Kathmandu",
                 "daily":{"time":["2026-05-15","2026-05-16"],
                          "weather_code":[63,1],
                          "temperature_2m_max":[24.0,25.0],
                          "temperature_2m_min":[16.0,17.0],
                          "precipitation_probability_max":[60,10]}}
            """.trimIndent(),
        ).use { server ->
            val client = OpenMeteoWeatherClient(
                baseGeocodingUrl = "http://127.0.0.1:${server.port}/geo",
                baseForecastUrl = "http://127.0.0.1:${server.port}/forecast",
            )
            val report = client.getWeather("Kathmandu", 2).getOrThrow()
            assertEquals(2, report.dailyForecast.size)
            assertEquals("Rain", report.dailyForecast[0].conditions)
            assertEquals(60, report.dailyForecast[0].precipitationProbabilityMaxPercent)
            assertEquals("Mainly clear", report.dailyForecast[1].conditions)
        }
    }

    @Test
    fun realClientRejectsMissingCurrentBlock() {
        fixtureServer(
            geocodeBody = """{"results":[{"name":"Kathmandu","country":"Nepal","latitude":27.7,"longitude":85.3}]}""",
            forecastBody = """{"timezone":"Asia/Kathmandu"}""",
        ).use { server ->
            val client = OpenMeteoWeatherClient(
                baseGeocodingUrl = "http://127.0.0.1:${server.port}/geo",
                baseForecastUrl = "http://127.0.0.1:${server.port}/forecast",
            )
            val error = client.getWeather("Kathmandu", 0).exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertTrue(error!!.message!!.contains("current", ignoreCase = true))
        }
    }

    @Test
    fun realClientRejectsUnsupportedUnits() {
        fixtureServer(
            geocodeBody = """{"results":[{"name":"Kathmandu","country":"Nepal","latitude":27.7,"longitude":85.3}]}""",
            forecastBody = """
                {"current":{"time":"2026-05-15T10:00","temperature_2m":72.0,"apparent_temperature":70.0,"relative_humidity_2m":55,"wind_speed_10m":10.0,"weather_code":2},
                 "current_units":{"temperature_2m":"°F","wind_speed_10m":"mph"},
                 "timezone":"Asia/Kathmandu"}
            """.trimIndent(),
        ).use { server ->
            val client = OpenMeteoWeatherClient(
                baseGeocodingUrl = "http://127.0.0.1:${server.port}/geo",
                baseForecastUrl = "http://127.0.0.1:${server.port}/forecast",
            )
            val error = client.getWeather("Kathmandu", 0).exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertTrue(error!!.message!!.contains("units", ignoreCase = true))
        }
    }

    @Test
    fun realClientHandlesLocationNotFound() {
        fixtureServer(
            geocodeBody = """{"results":[]}""",
            forecastBody = """{}""",
        ).use { server ->
            val client = OpenMeteoWeatherClient(
                baseGeocodingUrl = "http://127.0.0.1:${server.port}/geo",
                baseForecastUrl = "http://127.0.0.1:${server.port}/forecast",
            )
            val error = client.getWeather("Nowhereville", 0).exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertTrue(error!!.message!!.contains("not found", ignoreCase = true))
        }
    }

    @Test
    fun realClientHandlesHttpFailure() {
        TestHttpServer { request ->
            if (request.path.startsWith("/geo")) {
                val bytes = """{"results":[{"name":"Kathmandu","country":"Nepal","latitude":27.7,"longitude":85.3}]}""".toByteArray()
                TestHttpResponse(
                    status = 200,
                    headers = mapOf("Content-Type" to "application/json"),
                    body = bytes,
                )
            } else {
                TestHttpResponse(status = 500, body = "oops".toByteArray())
            }
        }.use { server ->
            val client = OpenMeteoWeatherClient(
                baseGeocodingUrl = "http://127.0.0.1:${server.port}/geo",
                baseForecastUrl = "http://127.0.0.1:${server.port}/forecast",
            )
            val error = client.getWeather("Kathmandu", 0).exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertTrue(error!!.message!!.contains("temporarily unavailable", ignoreCase = true))
        }
    }

    private fun sampleReport() = WeatherClient.WeatherReport(
        location = "Kathmandu, Nepal",
        temperatureC = 22.4,
        feelsLikeC = 21.0,
        conditions = "Partly cloudy",
        humidityPercent = 55,
        windSpeedKmh = 6.2,
        observedAt = "2026-05-15T10:00",
        timezone = "Asia/Kathmandu",
        units = "temperature °C, wind km/h",
    )

    private fun fixtureServer(geocodeBody: String, forecastBody: String): TestHttpServer {
        return TestHttpServer { request ->
            val body = if (request.path.startsWith("/geo")) geocodeBody else forecastBody
            TestHttpResponse(
                status = 200,
                headers = mapOf("Content-Type" to "application/json"),
                body = body.toByteArray(),
            )
        }
    }
}
