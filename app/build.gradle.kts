plugins {
    id("com.android.application")
}

// Single source of truth for the stable ARM64 GeckoView dependency.
val geckoViewVersion = "162.0.20261218144139"

// Release signing is supplied through environment variables, never stored in source.
val releaseStorePath = providers.environmentVariable("BOTOVA_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("BOTOVA_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("BOTOVA_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("BOTOVA_RELEASE_KEY_PASSWORD").orNull
val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() && !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    buildFeatures {
        buildConfig = true
    }

    namespace = "com.botova.browser"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.botova.browser"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "4.1.1"
        buildConfigField("String", "GECKOVIEW_VERSION", "\"$geckoViewVersion\"")

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module"
            )
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:$geckoViewVersion")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime:2.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
}
