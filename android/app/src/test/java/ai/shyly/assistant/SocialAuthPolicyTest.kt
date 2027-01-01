package ai.shyly.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialAuthPolicyTest {
    @Test fun googleIsConfiguredByDefault() {
        // 6.2.0 bakes the public Google Web client ID as the BuildConfig
        // fallback, so the Google button runs Credential Manager instead
        // of showing the setup-needed sheet.
        assertTrue(BuildConfig.GOOGLE_WEB_CLIENT_ID.endsWith(".apps.googleusercontent.com"))
        assertTrue(SocialAuthPolicy.isConfigured(SocialProvider.GOOGLE))
    }
    @Test fun postBodyUsesIdTokenForGoogle() {
        assertEquals(
            "id_token=abc+123&providerId=google.com",
            SocialAuthPolicy.postBody(SocialProvider.GOOGLE, "abc 123"),
        )
    }
    @Test fun postBodyUsesAccessTokenForGithubAndFacebook() {
        assertTrue(SocialAuthPolicy.postBody(SocialProvider.GITHUB, "tok")
            .startsWith("access_token=tok&providerId=github.com"))
        assertTrue(SocialAuthPolicy.postBody(SocialProvider.FACEBOOK, "tok")
            .startsWith("access_token=tok&providerId=facebook.com"))
    }
    @Test fun operationNotAllowedExplainsFirebaseSetup() {
        val msg = SocialAuthPolicy.readableError(SocialProvider.GITHUB, "OPERATION_NOT_ALLOWED")
        assertTrue(msg.contains("Firebase"))
    }
    @Test fun setupMessageIsShortAndStepsAreExact() {
        SocialProvider.entries.forEach { provider ->
            assertTrue(SocialAuthPolicy.setupMessage(provider).length < 60)
            assertEquals(3, SocialAuthPolicy.setupSteps(provider).size)
            assertTrue(SocialAuthPolicy.setupSteps(provider).first().contains("Firebase"))
        }
    }
    @Test fun facebookUrlUsesShylyRedirect() {
        val url = SocialAuthPolicy.facebookAuthUrl("12345")
        assertTrue(url.contains("client_id=12345"))
        assertTrue(url.contains("shyly%3A%2F%2Fauth%2Ffacebook"))
    }
}
