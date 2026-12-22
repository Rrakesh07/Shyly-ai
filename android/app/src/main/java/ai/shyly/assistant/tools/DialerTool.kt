package ai.shyly.assistant.tools

internal class DialerTool(private val launcher: DialerLauncher) : AssistantTool {
    override val name = "open_dialer"
    override val purpose = "Open the phone dialer with a phone number (does not place the call)"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "phoneNumber",
                description = "Phone number to open in the dialer (for example +9779812345678)",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 40,
            )
        )
    )
    // ACTION_DIAL opens the dialer with the number prefilled; it does not place
    // a call and Android does not require CALL_PHONE for it. Confirmation is
    // still required by the tool's safety classification.
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.REQUIRED
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val raw = args.text("phoneNumber")?.trim().orEmpty()
        val normalized = normalizePhoneNumber(raw)
            ?: return ToolResult.Failure("Invalid phone number.")
        if (!launcher.canOpen(normalized)) {
            return ToolResult.Failure("No dialer application is available.")
        }
        return when (val result = launcher.open(normalized)) {
            is DialerLauncher.DialResult.Accepted ->
                ToolResult.Success("Dialer open request accepted for $normalized. The call was not placed.")
            is DialerLauncher.DialResult.NotFound ->
                ToolResult.Failure("No dialer application is available.")
            is DialerLauncher.DialResult.Failed ->
                ToolResult.Failure(result.reason)
        }
    }

    companion object {
        private val ALLOWED = Regex("^[+0-9 ()\\-]{1,40}$")

        fun normalizePhoneNumber(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isBlank() || trimmed.length > 40) return null
            if (!ALLOWED.matches(trimmed)) return null
            // Must contain at least 3 digits and not absurdly many.
            val digits = trimmed.filter { it.isDigit() }
            if (digits.length < 3 || digits.length > 20) return null
            // Only one leading + allowed.
            if (trimmed.count { it == '+' } > 1) return null
            if ('+' in trimmed && !trimmed.startsWith('+')) return null
            // Reject if it contains letters/control chars (regex already does) or only formatting.
            val normalized = buildString {
                var seenPlus = false
                for (c in trimmed) {
                    when {
                        c == '+' && !seenPlus -> { append(c); seenPlus = true }
                        c.isDigit() -> append(c)
                        c == ' ' || c == '-' || c == '(' || c == ')' -> { /* strip safe formatting */ }
                    }
                }
            }
            if (normalized.isBlank()) return null
            val digitCount = normalized.count { it.isDigit() }
            if (digitCount < 3 || digitCount > 20) return null
            return normalized
        }
    }
}
