import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Нұсқа — android/version.properties (негізгі жобаның package.json нұсқасынан тәуелсіз)
val versionProps = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }

// Шығарылым қолтаңбасы: CI-да құпиялардан (ANDROID_KEYSTORE_*), жергілікті — keystore.properties. Жоқ болса — release жиналмайды.
val signingProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? = signingProps.getProperty(key) ?: System.getenv(env)

// Google Play қызметтері жоқ құрылғыларда синхрондау үшін браузер арқылы кіру — жұмыс үстеліндегі «Desktop app» OAuth клиенті
// (docs/SYNC.md). Ретімен: MURA_GOOGLE_CLIENT_ID / MURA_GOOGLE_CLIENT_SECRET (CI құпиялары), main/sync/google-oauth.local.json
// (жергілікті, gitignore). Жоқ болса — бос: ондай құрылғыда «бапталмаған» деп хабарланады.
fun oauthValue(key: String, env: String): String {
    System.getenv(env)?.takeIf { it.isNotBlank() }?.let { return it }
    val f = rootProject.file("../main/sync/google-oauth.local.json")
    if (!f.isFile) return ""
    return Regex("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").find(f.readText())?.groupValues?.get(1).orEmpty()
}
fun quoted(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "io.github.berikkkk.muragis.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.berikkkk.muragis.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = versionProps.getProperty("versionCode").toInt()
        versionName = versionProps.getProperty("versionName")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        buildConfigField("String", "GOOGLE_CLIENT_ID", quoted(oauthValue("clientId", "MURA_GOOGLE_CLIENT_ID")))
        buildConfigField("String", "GOOGLE_CLIENT_SECRET", quoted(oauthValue("clientSecret", "MURA_GOOGLE_CLIENT_SECRET")))
    }

    signingConfigs {
        val store = signingValue("storeFile", "ANDROID_KEYSTORE_FILE")
        if (store != null && file(store).isFile) {
            create("release") {
                storeFile = file(store)
                storePassword = signingValue("storePassword", "ANDROID_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "ANDROID_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = false
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module")
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += setOf("MissingTranslation")
        warningsAsErrors = false
    }

    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "MuraGIS-Android-${versionName}.apk"
        }
    }
}

dependencies {
    implementation(project(":core"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // Синхрондау: Google аккаунтымен кіру (AuthorizationClient, тек drive.appdata рұқсаты); Drive API — тікелей HTTPS (sync/GoogleDrive.kt)
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // Карта қозғалтқышы: MapLibre Native (BSD-2-Clause), офлайн/растр/вектор қабаттары, GPU арқылы көрсету
    implementation("org.maplibre.gl:android-sdk:11.8.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
