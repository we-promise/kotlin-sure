import java.time.LocalDate

plugins {
    id("com.android.application") version "9.1.1" apply false
    kotlin("jvm") version "2.2.21" apply false
    kotlin("plugin.compose") version "2.2.21" apply false
    kotlin("plugin.serialization") version "2.2.21" apply false
}

// The first alpha used digits 1 (phone) and 2 (watch). Both must be upgradable.
// Each new pair puts the phone last so it can repair a sideload of the watch APK.
val sureVersion = providers.gradleProperty("sureVersionName").get()
val calendarVersion = Regex("""(20[0-9]{2})\.([1-9][0-9]?)\.([1-9][0-9]?)(-alpha)?""")
    .matchEntire(sureVersion) ?: error("Expected sureVersionName in YYYY.M.D or YYYY.M.D-alpha format")
val (year, month, day, suffix) = calendarVersion.destructured
val releaseDate = LocalDate.of(year.toInt(), month.toInt(), day.toInt())
val dateCode = releaseDate.year * 10_000 + releaseDate.monthValue * 100 + releaseDate.dayOfMonth
extra["sureVersionBase"] = dateCode * 10 + if (suffix == "-alpha") 2 else 4
