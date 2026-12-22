package ai.shyly.assistant.tools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSchemaTest {
    private val schema = ToolSchema(listOf(
        ToolParameter("name", "Name", ToolValueType.STRING),
        ToolParameter("count", "Count", ToolValueType.INTEGER),
        ToolParameter("ratio", "Ratio", ToolValueType.NUMBER, required = false),
        ToolParameter("enabled", "Enabled", ToolValueType.BOOLEAN, required = false),
    ))

    private fun validate(json: String): ToolArgumentValidation =
        schema.validate(JSONObject(json))

    @Test
    fun acceptsTypedArgumentsAndKeepsValuesTyped() {
        val result = validate("""{"name":"Camera","count":2,"ratio":0.5,"enabled":true}""")
        assertTrue(result is ToolArgumentValidation.Valid)
        val args = (result as ToolArgumentValidation.Valid).arguments
        assertEquals("Camera", args.text("name"))
        assertEquals(2L, args.integer("count"))
        assertEquals(0.5, args.number("ratio")!!, 0.0)
        assertEquals(true, args.boolean("enabled"))
    }

    @Test
    fun optionalArgumentsMayBeOmitted() {
        val result = validate("""{"name":"Camera","count":1}""")
        assertTrue(result is ToolArgumentValidation.Valid)
        val args = (result as ToolArgumentValidation.Valid).arguments
        assertEquals(null, args.number("ratio"))
        assertEquals(null, args.boolean("enabled"))
    }

    @Test
    fun rejectsUnknownMissingAndMistypedArguments() {
        val invalid = listOf(
            """{"name":"Camera","count":1,"extra":"x"}""",
            """{"name":"Camera"}""",
            """{"name":"Camera","count":"2"}""",
            """{"name":"Camera","count":2.5}""",
            """{"name":7,"count":1}""",
            """{"name":"Camera","count":1,"enabled":"yes"}""",
            """{"name":"   ","count":1}""",
            """{"name":"Camera","count":true}""",
        )
        for (json in invalid) {
            assertTrue("Expected rejection: $json", validate(json) is ToolArgumentValidation.Invalid)
        }
    }

    @Test
    fun rejectsControlCharactersAndOversizedText() {
        assertTrue(validate("""{"name":"Cam\u0000era","count":1}""") is ToolArgumentValidation.Invalid)
        val long = "x".repeat(ToolSchema.DEFAULT_STRING_LENGTH + 1)
        assertTrue(validate("""{"name":"$long","count":1}""") is ToolArgumentValidation.Invalid)
    }

    @Test
    fun parameterNamesAndDescriptionsAreStrict() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolParameter("bad name", "Description", ToolValueType.STRING)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ToolParameter("name", "", ToolValueType.STRING)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ToolSchema(listOf(
                ToolParameter("name", "One", ToolValueType.STRING),
                ToolParameter("name", "Two", ToolValueType.STRING),
            ))
        }
    }

    @Test
    fun schemaJsonIsTheGatewayShape() {
        val parameters = schema.parametersJson()
        assertEquals("object", parameters.getString("type"))
        assertEquals(false, parameters.getBoolean("additionalProperties"))
        val properties = parameters.getJSONObject("properties")
        assertEquals("string", properties.getJSONObject("name").getString("type"))
        assertEquals("integer", properties.getJSONObject("count").getString("type"))
        val required = parameters.getJSONArray("required")
        assertEquals(2, required.length())
    }
}
