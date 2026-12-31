import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val signingProps = Properties().apply {
    val file = rootProject.file(".signing/signing.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val sharedStorePath: String? = System.getenv("SIGNING_KEYSTORE_PATH")
    ?: signingProps.getProperty("storeFile")?.let { rootProject.file(it).absolutePath }
val sharedStorePass: String? = System.getenv("SIGNING_STORE_PASSWORD")
    ?: signingProps.getProperty("storePassword")
val sharedKeyAlias: String? = System.getenv("SIGNING_KEY_ALIAS")
    ?: signingProps.getProperty("keyAlias")
val sharedKeyPass: String? = System.getenv("SIGNING_KEY_PASSWORD")
    ?: signingProps.getProperty("keyPassword")
val hasSharedSigning = !sharedStorePath.isNullOrBlank() &&
    file(sharedStorePath).exists() &&
    !sharedStorePass.isNullOrBlank() &&
    !sharedKeyAlias.isNullOrBlank() &&
    !sharedKeyPass.isNullOrBlank()

android {
    namespace = "com.offlinemaps.phone"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.offlinemaps.phone"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "1.0.16"
    }

    signingConfigs {
        if (hasSharedSigning) {
            create("shared") {
                storeFile = file(sharedStorePath!!)
                storePassword = sharedStorePass
                keyAlias = sharedKeyAlias
                keyPassword = sharedKeyPass
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (hasSharedSigning) {
                signingConfig = signingConfigs.getByName("shared")
            }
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

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":data-offline"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Offline vector maps via MapLibre Native (no proprietary online tile key required)
    implementation(libs.maplibre.android)

    // Android Auto navigation templates
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
