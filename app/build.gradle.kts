plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.lexia.player"
    compileSdk = 35

    defaultConfig {
        minSdk = 22
        targetSdk = 34
        versionCode = 45
        versionName = "1.19.4"
    }

    // Version « direct » : installation via Downloader, sans achat (usage personnel).
    // Version « amazon » : publiée sur l'Amazon Appstore, gratuit, Premium offert au départ puis payant.
    // Les codes cadeaux (billing/GiftCodes.kt) débloquent les versions amazon et play.
    flavorDimensions += "store"
    productFlavors {
        create("direct") {
            dimension = "store"
            applicationId = "com.lexia.player"
            buildConfigField("String", "STORE_URL", "\"\"")
        }
        create("amazon") {
            dimension = "store"
            applicationId = "com.alftv.pro"
            buildConfigField("String", "STORE_URL", "\"https://www.amazon.com/gp/mas/dl/android?p=com.alftv.pro\"")
        }
        // Version « play » : Google Play Store (Android TV / Google TV), essai gratuit puis Google Play Billing.
        // Google Play Billing 8 demande Android 6 (API 23) ; Google Play exige une cible récente (API 35).
        create("play") {
            dimension = "store"
            applicationId = "com.alftv.pro"
            minSdk = 23
            targetSdk = 35
            buildConfigField("String", "STORE_URL", "\"https://play.google.com/store/apps/details?id=com.alftv.pro\"")
        }
    }

    // Clé de signature définitive fournie par la CI (secrets GitHub), sinon clé de debug.
    val keystorePath: String? = System.getenv("SIGNING_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Essai à côté de l'appli installée, sans y toucher.
        debug { applicationIdSuffix = ".essai" }
        release {
            // Réduction du code et des ressources : l'APK Amazon doit rester sous 10 Mo.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "release" else "debug")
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
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3")

    // Vérification Ed25519 des codes cadeaux (API légère de BouncyCastle, réduite par R8).
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")

    "amazonImplementation"("com.amazon.device:amazon-appstore-sdk:3.0.9")
    // Google Play Billing 8 (bibliothèque Java : billing-ktx 8.3 exige Kotlin 2.2, ses extensions ne servent pas ici).
    "playImplementation"("com.android.billingclient:billing:8.3.0")

    testImplementation("junit:junit:4.13.2")
    // org.json réel pour les tests JVM (l'android.jar de compilation n'en contient que des bouchons).
    testImplementation("org.json:json:20240303")
}
