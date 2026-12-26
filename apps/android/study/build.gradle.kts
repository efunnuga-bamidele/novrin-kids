// Novrin Study for Android: lessons, practice and topic tests (docs/specs/STUDY_APP.md, docs/ADR/0001). It has no
// internet access and no account: every lesson, grade and earned minute comes from Novrin Kids over a bound service
// (contract/StudyContract.kt).
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "org.novrin.study"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.novrin.study"
        minSdk = 29
        targetSdk = 37
        // The release workflow passes both from the tag (scripts/android-version.sh): every release is an upgrade.
        versionCode = providers.gradleProperty("novrin.versionCode").getOrElse("1").toInt()
        versionName = providers.gradleProperty("novrin.versionName").getOrElse("0.5.0")
        buildConfigField("boolean", "SAMPLE_CONTENT", "false")
    }

    // Release signing reads only environment variables (docs/ANDROID_PROVISIONING.md, "Release signing").
    // It must be the same key as Novrin Kids: the study service's permission is signature-level, so an APK signed with
    // any other key is refused by Novrin Kids.
    val releaseKeystore = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
    signingConfigs {
        create("release") {
            if (releaseKeystore != null) {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // The test copy: its own package and name ("Novrin Study (test)", src/debug/res), so it installs next to the
        // released app. Built with -Pnovrin.studySample=true it shows built-in sample lessons (data/FakeStudyClient.kt)
        // instead of asking Novrin Kids, so the screens can be tried on a phone without the study service.
        debug {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            val sample = providers.gradleProperty("novrin.studySample").getOrElse("false").toBoolean()
            buildConfigField("boolean", "SAMPLE_CONTENT", sample.toString())
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.all { test ->
            test.useJUnitPlatform()
            test.testLogging {
                events("passed", "skipped", "failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
            test.afterSuite(KotlinClosure2<TestDescriptor, TestResult, Unit>({ desc, result ->
                if (desc.parent == null) {
                    println("STUDY TESTS: ${result.testCount} run, ${result.successfulTestCount} passed, ${result.failedTestCount} failed, ${result.skippedTestCount} skipped")
                }
            }))
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
