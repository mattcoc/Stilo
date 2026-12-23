plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Variante per il video promozionale (-Pstilo.demo=true): app separata con contenuti di esempio.
// Senza la proprietà la build resta identica e il codice in src/demo non viene compilato.
val demo = providers.gradleProperty("stilo.demo").orNull == "true"

android {
    namespace = "com.matteo.stilo"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.matteo.stilo"
        minSdk = 29
        targetSdk = 36
        versionCode = 7
        versionName = "1.2.1"
        // Da dove arrivano gli aggiornamenti: le release di questo repository GitHub.
        // Chi pubblica un fork può indicare il proprio con -Pstilo.updateRepo=utente/repo, o "" per spegnerli.
        val updateRepo = if (demo) "" else providers.gradleProperty("stilo.updateRepo").getOrElse("mattcoc/Stilo")
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        if (demo) applicationIdSuffix = ".demo"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // App personale: firmata con la chiave di debug di questo PC, così gli aggiornamenti
            // si installano sopra la versione precedente senza perdere le note.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        generateLocaleConfig = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Le librerie native si comprimono: l'APK si scarica da GitHub e il riconoscitore pesa molto.
        jniLibs.useLegacyPackaging = true
        // x86 a 32 bit serve solo a vecchi emulatori.
        jniLibs.excludes += "lib/x86/**"
    }
    if (demo) {
        sourceSets {
            getByName("main") {
                java.srcDir("src/demo/java")
                kotlin.srcDir("src/demo/java")
                assets.srcDir("src/demo/assets")
            }
            // Il manifest della demo si aggiunge a quello principale (avvio, controllo da adb).
            getByName("release").manifest.srcFile("src/demo/AndroidManifest.xml")
            getByName("debug").manifest.srcFile("src/demo/AndroidManifest.xml")
        }
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.ink.brush.ExperimentalInkCustomBrushApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.ink.authoring)
    implementation(libs.ink.brush)
    implementation(libs.ink.strokes)
    implementation(libs.ink.geometry)
    implementation(libs.ink.rendering)
    implementation(libs.motion.prediction)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.mlkit.digital.ink)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
