# Notices and provenance

## Sure

This is the Kotlin Android client for the [we-promise Sure project](https://github.com/we-promise). It ports product behavior and adapts resources from [swift-sure at e4220205a29a](https://github.com/we-promise/swift-sure/tree/e4220205a29a83a8bd654c6b9fa85a14efd7219d). The repository carries the same [PolyForm Perimeter License 2.0.0-pre.3](../LICENSE.md).

- The Sure wordmark, eight launcher designs and tab and feature symbols come from the [Swift asset catalog](https://github.com/we-promise/swift-sure/tree/e4220205a29a83a8bd654c6b9fa85a14efd7219d/App/Assets.xcassets). Android uses adaptive icon layers and drawable vectors.
- The synthetic contract fixtures in [core tests](../core/src/test/resources/fixtures) originate in the [Swift test fixtures](https://github.com/we-promise/swift-sure/tree/e4220205a29a83a8bd654c6b9fa85a14efd7219d/Tests/SureTests/Infrastructure/API/Fixtures). The Android test server also uses locally constructed, fictional examples.
- The screenshots in [images](images) show this Android client and its Wear OS companion with test data.

## Font and photography

Manrope is copyright 2018 The Manrope Project Authors. The bundled variable font is distributed under the [SIL Open Font License, version 1.1](Manrope-OFL.txt).

The welcome photograph is [Moraine Lake by Gorgo](https://commons.wikimedia.org/wiki/File:Moraine_Lake_17092005.jpg), released into the public domain by its author and bundled with the [Swift first-run assets](https://github.com/we-promise/swift-sure/tree/e4220205a29a83a8bd654c6b9fa85a14efd7219d/App/Assets.xcassets/FirstRunBackdrop.imageset). The chart illustration and overlays are drawn by Compose.

## Obtainium

The README uses the [official Obtainium badge](https://github.com/ImranR98/Obtainium/blob/9f0bb2c82a4d91361f5c2f709a3f730cd9d39629/assets/graphics/badge_obtainium.png) and the project's [app link format](https://github.com/ImranR98/apps.obtainium.imranr.dev/blob/main/BADGING.md). The badge is only used in documentation.

## Build and libraries

The [Gradle wrapper](https://github.com/gradle/gradle/tree/v9.3.1/gradle/wrapper) is part of Gradle and is licensed under [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). Direct dependencies are declared in the Gradle files for [app](../app/build.gradle.kts), [core](../core/build.gradle.kts), [wear](../wear/build.gradle.kts) and [wearlink](../wearlink/build.gradle.kts). Chat uses [commonmark-java](https://github.com/commonmark/commonmark-java) and its tables extension. Both carry the same [BSD license](../app/src/main/resources/META-INF/third_party_licenses/commonmark/LICENSE.txt), which is included in the phone APK. AndroidX, Kotlin, kotlinx libraries, OkHttp, Google Play services and ML Kit retain their own terms. Review the resolved release dependencies and applicable notices when preparing a distribution.
