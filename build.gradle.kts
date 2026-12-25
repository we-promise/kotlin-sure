plugins {
    id("com.android.application") version "9.1.1" apply false
    kotlin("jvm") version "2.2.21" apply false
    kotlin("plugin.compose") version "2.2.21" apply false
    kotlin("plugin.serialization") version "2.2.21" apply false
}

// Both APKs share an application ID. Reserve the final digit for the device.
// A monthly release has patch 00, followed by patches 1 through 99.
val sureVersion = providers.gradleProperty("sureVersionName").get()
val calendarVersion = Regex("""(20[0-9]{2})\.([1-9]|1[0-2])(?:\.([1-9][0-9]?))?""")
    .matchEntire(sureVersion) ?: error("Expected sureVersionName in YYYY.M or YYYY.M.patch format")
val (year, month, patch) = calendarVersion.destructured
extra["sureVersionBase"] = year.toInt() * 100_000 + month.toInt() * 1_000 + (patch.toIntOrNull() ?: 0) * 10
