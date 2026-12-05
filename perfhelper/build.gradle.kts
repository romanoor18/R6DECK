plugins {
    id("com.android.application")
}

// RetroHome Perf Helper: a tiny companion app (no launcher icon) that switches the Retroid
// performance mode for RetroHome.
//
// Why a separate app: the mode lives in the non-public system setting "performance_mode".
// Android blocks apps that target API 23+ from writing non-public system settings, but still
// allows it (with a log warning) for apps targeting API 22, which also get WRITE_SETTINGS at
// install time. RetroHome itself must target a modern API level, so only this helper targets 22.
// It only answers callers signed with the same key (i.e. RetroHome).
android {
    namespace = "com.retrohome.perfhelper"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.retrohome.perfhelper"
        minSdk = 22
        @Suppress("ExpiredTargetSdkVersion", "OldTargetApi")
        targetSdk = 22
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Same key as RetroHome: the helper checks that its caller has a matching signature
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // The old targetSdk is intentional (see above)
        checkReleaseBuilds = false
        abortOnError = false
    }
}
