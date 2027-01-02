plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pogoivoverlay"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pogoivoverlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "3.5.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Fixed signing key so every CI build (and in-app update) shares the same signature.
    // Without this, GitHub Actions runners would use a fresh ephemeral debug.keystore each run
    // and Android would reject the downloaded update with a signature mismatch.
    signingConfigs {
        create("shared") {
            storeFile = file("pogo-shared.keystore")
            storePassword = "pogoshared"
            keyAlias = "pogoshared"
            keyPassword = "pogoshared"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = false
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    sourceSets {
        getByName("test") {
            // Expose the bundled assets to JVM unit tests (PokemonDatabase auto-loads these).
            resources.srcDir("src/main/assets")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-korean:16.0.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
