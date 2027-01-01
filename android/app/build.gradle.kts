plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}
val gateway = "https://shyly-ai-gateway-rakesh-2027.onrender.com/v1/chat"
// Debug builds default to a local gateway (`adb reverse tcp:8765 tcp:8765`).
// CI overrides this with the production HTTPS gateway so the distributed
// debug APK can reach the live backend on a physical phone.
val debugChatUrl = (providers.gradleProperty("SHYLY_DEBUG_CHAT_URL").orNull
    ?: providers.environmentVariable("SHYLY_DEBUG_CHAT_URL").orNull)
    ?.takeIf { it.isNotBlank() }
    ?: "http://127.0.0.1:8765/v1/chat"
require(Regex("https://[a-zA-Z0-9.-]+/v1/chat|http://127\\.0\\.0\\.1:[0-9]+/v1/chat").matches(debugChatUrl)) {
    "Expected SHYLY_DEBUG_CHAT_URL to be HTTPS /v1/chat or http://127.0.0.1:<port>/v1/chat"
}
val firebaseKey = providers.environmentVariable("SHYLY_FIREBASE_CLIENT_KEY").orElse("").get()
// Social login client IDs (public identifiers, not secrets). The Google
// Web client ID is baked in as the default so the Google button runs the
// real Credential Manager flow out of the box; the build environment can
// still override it. GitHub/Facebook stay empty until enabled, and the app
// shows a setup-needed message for them instead of faking sign-in.
// See docs/SOCIAL_LOGIN.md.
val googleWebClientId = providers.environmentVariable("SHYLY_GOOGLE_WEB_CLIENT_ID").orNull
    ?.takeIf { it.isNotBlank() }
    ?: "549448802060-a60qhsuhqhpm6l155u0g73tbojkp8go5.apps.googleusercontent.com"
val githubClientId = providers.environmentVariable("SHYLY_GITHUB_CLIENT_ID").orElse("").get()
val facebookAppId = providers.environmentVariable("SHYLY_FACEBOOK_APP_ID").orElse("").get()
require(Regex("[0-9]+-[a-z0-9]+\\.apps\\.googleusercontent\\.com").matches(googleWebClientId)) {
    "Invalid Google Web client ID format"
}
require(Regex("https://[a-zA-Z0-9.-]+/v1/chat").matches(gateway)) { "Expected HTTPS gateway /v1/chat" }
require(firebaseKey.isEmpty() || Regex("[A-Za-z0-9_-]{16,100}").matches(firebaseKey)) { "Invalid Firebase public client key format" }
val signingFields = listOf("SHYLY_KEYSTORE_PATH", "SHYLY_KEY_ALIAS", "SHYLY_STORE_PASSWORD", "SHYLY_KEY_PASSWORD").map { providers.environmentVariable(it).orNull }
val hasSigning = signingFields.all { !it.isNullOrBlank() }
require(hasSigning || signingFields.all { it == null }) { "Supply all four release signing settings together" }

// Optional stable debug signing identity supplied by CI (never committed).
// When absent, Gradle keeps AGP's normal debug signing so local builds and unit
// tests work without any keystore secrets.
val debugKeystorePath = (providers.gradleProperty("SHYLY_DEBUG_KEYSTORE_PATH").orNull
    ?: providers.environmentVariable("SHYLY_DEBUG_KEYSTORE_PATH").orNull)
    ?.takeIf { it.isNotBlank() }
val debugKeyAlias = providers.environmentVariable("SHYLY_DEBUG_KEY_ALIAS").orNull.orEmpty()
val debugStorePassword = providers.environmentVariable("SHYLY_DEBUG_STORE_PASSWORD").orNull.orEmpty()
val debugKeyPassword = providers.environmentVariable("SHYLY_DEBUG_KEY_PASSWORD").orNull.orEmpty()
if (debugKeystorePath != null) {
    require(debugKeyAlias.isNotBlank() && debugStorePassword.isNotBlank() && debugKeyPassword.isNotBlank()) {
        "SHYLY_DEBUG_KEYSTORE_PATH requires SHYLY_DEBUG_KEY_ALIAS, SHYLY_DEBUG_STORE_PASSWORD and SHYLY_DEBUG_KEY_PASSWORD"
    }
    require(file(debugKeystorePath).isFile) { "Debug keystore not found at $debugKeystorePath" }
}
android {
    namespace = "ai.shyly.assistant"
    compileSdk = 35
    defaultConfig {
        applicationId = "ai.shyly.assistant.v2"
        minSdk = 26
        targetSdk = 35
        versionCode = (providers.gradleProperty("SHYLY_VERSION_CODE").orNull?.toIntOrNull() ?: 70)
        versionName = providers.gradleProperty("SHYLY_VERSION_NAME").orNull?.takeIf { it.isNotBlank() } ?: "7.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 5.0 bundled ML Kit native brains: ship arm64 (modern phones,
        // incl. Rakesh's Nothing Phone) instead of 4 ABIs at 200MB+.
        ndk { abiFilters += listOf("arm64-v8a") }
        buildConfigField("String", "CHAT_URL", "\"$gateway\"")
        buildConfigField("String", "FIREBASE_KEY", "\"$firebaseKey\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("String", "GITHUB_CLIENT_ID", "\"$githubClientId\"")
        buildConfigField("String", "FACEBOOK_APP_ID", "\"$facebookAppId\"")
    }
    if (hasSigning) signingConfigs.create("production") {
        storeFile = file(requireNotNull(signingFields[0]))
        keyAlias = signingFields[1]
        storePassword = signingFields[2]
        keyPassword = signingFields[3]
    }
    if (debugKeystorePath != null) signingConfigs.getByName("debug").apply {
        storeFile = file(debugKeystorePath)
        keyAlias = debugKeyAlias
        storePassword = debugStorePassword
        keyPassword = debugKeyPassword
    }
    buildTypes {
        release {
            if (gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }) {
                require(firebaseKey.isNotEmpty()) { "Release requires SHYLY_FIREBASE_CLIENT_KEY from the protected build environment" }
                if (hasSigning) {
                    require(gateway.isNotEmpty()) { "Release signing requires gateway configuration" }
                    signingConfig = signingConfigs.getByName("production")
                }
            }
        }
        debug {
            if (debugKeystorePath != null) signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "CHAT_URL", "\"$debugChatUrl\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets {
        // Room's MigrationTestHelper reads the exported schemas from assets.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}
kapt {
    arguments { arg("room.schemaLocation", "$projectDir/schemas") }
}
configurations.configureEach {
    resolutionStrategy.force(
        "androidx.lifecycle:lifecycle-runtime:2.6.2",
        "androidx.lifecycle:lifecycle-runtime-ktx:2.6.2",
        "androidx.lifecycle:lifecycle-viewmodel:2.6.2",
        "androidx.lifecycle:lifecycle-viewmodel-ktx:2.6.2",
    )
}
dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(bom)
    androidTestImplementation(bom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.6.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")
    // ML Kit poms request lifecycle as type=aar; 2.8.x KMP redirect artifacts
    // duplicate classes with -android variants, so pin the classic AAR line.

    implementation("androidx.compose.material3:material3")
    // @Preview annotations in main sources (auth/appearance previews).
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Google sign-in via Credential Manager (idToken -> Firebase REST).
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Shyly 5.0 on-device brains (bundled ML Kit models/native libs).
    // OCR + vision for screen reading, language/smart-reply/entity for
    // messages, translate engine for EN/HI/NE. Models ship in the APK.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:object-detection:17.0.2")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:language-id:17.0.6")
    implementation("com.google.mlkit:smart-reply:17.0.4")
    implementation("com.google.mlkit:entity-extraction:16.0.0-beta6")
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.room:room-testing:2.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
