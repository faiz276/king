plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.fanclub.kinglive"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "com.fanclub.kinglive"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.0"
    }
    buildFeatures { buildConfig = true }
    defaultConfig {
        // Pack server. Debug builds can point elsewhere for testing: -PpacksUrl=http://10.0.2.2:10000/v1/
        val packsUrl = (project.findProperty("packsUrl") as String?) ?: "https://kinglive-packs.onrender.com/v1/"
        buildConfigField("String", "PACKS_URL", "\"$packsUrl\"")
    }
    // Release signing: the official key is never in this repo. Builds without it are signed with the debug key.
    val ks = System.getenv("KINGLIVE_KEYSTORE")
    signingConfigs {
        if (ks != null && file(ks).exists()) create("release") {
            storeFile = file(ks)
            storePassword = System.getenv("KINGLIVE_KEYSTORE_PASS")
            keyAlias = System.getenv("KINGLIVE_KEY_ALIAS") ?: "kinglive"
            keyPassword = System.getenv("KINGLIVE_KEY_PASS") ?: System.getenv("KINGLIVE_KEYSTORE_PASS")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlin { jvmToolchain(17) }
    androidResources { noCompress += listOf("jpg", "png") }
    testOptions { unitTests.isReturnDefaultValues = true }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
