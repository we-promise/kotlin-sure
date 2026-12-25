import com.android.build.api.variant.HostTestBuilder
import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

// Only opt-in debug builds may read this file. Validate before generating any source.
val reportingConfig = Properties().apply {
    val local = rootProject.file("config/Debug.local.properties")
    if (providers.gradleProperty("sureReporting").orNull == "true" && local.isFile) {
        local.inputStream().use(::load)
    }
}
fun reportingEndpoint(key: String, dsn: Boolean): String {
    val raw = reportingConfig.getProperty(key).orEmpty().trim()
    val url = runCatching { URI(raw) }.getOrNull() ?: return ""
    if (url.scheme != "https" || url.host.isNullOrBlank() || url.rawFragment != null ||
        url.rawQuery != null || url.port != -1 && url.port !in 1..65535 || url.normalize() != url) return ""
    return if (dsn) {
        raw.takeIf {
            url.rawUserInfo?.matches(Regex("[a-zA-Z0-9_-]{8,128}")) == true &&
                url.rawPath.matches(Regex("(/[a-zA-Z0-9_-]+)*/[1-9][0-9]*"))
        }.orEmpty()
    } else raw.trimEnd('/').takeIf {
        url.rawUserInfo == null && url.rawPath in setOf("", "/")
    }.orEmpty()
}
val usageHost = reportingEndpoint("SURE_POSTHOG_HOST", false)
val usageToken = reportingConfig.getProperty("SURE_POSTHOG_PROJECT_TOKEN").orEmpty().trim().takeIf {
    usageHost.isNotEmpty() && it.matches(Regex("phc_[A-Za-z0-9_-]{8,160}"))
}.orEmpty()
val publicDsn = reportingEndpoint("SURE_SENTRY_DSN", true)

android {
    namespace = "am.sure.insights"
    compileSdk = 36
    sourceSets.getByName("main").res.directories.add("../brand/res")
    sourceSets.getByName("androidTest").assets.directories.add("../core/src/test/resources")
    defaultConfig {
        applicationId = "am.sure.insights"
        minSdk = 26
        targetSdk = 36
        versionCode = (rootProject.extra["sureVersionBase"] as Int) + 2
        versionName = providers.gradleProperty("sureVersionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "USAGE_HOST", "\"$usageHost\"")
            buildConfigField("String", "USAGE_TOKEN", "\"$usageToken\"")
            buildConfigField("String", "PUBLIC_DSN", "\"$publicDsn\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Exercise the policy shipped to users, even though device tests target debug.
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    it.hostTests.getValue(HostTestBuilder.UNIT_TEST_TYPE).enable = true
}

dependencies {
    implementation(project(":core"))
    implementation(project(":wearlink"))
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.33.0")
    val compose = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(compose)
    androidTestImplementation(compose)
    androidTestImplementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("com.squareup.okhttp3:okhttp:5.3.2")
    debugImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    debugImplementation("io.sentry:sentry:8.69.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(kotlin("test-junit"))
    testImplementation("com.squareup.okhttp3:okhttp:5.3.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
