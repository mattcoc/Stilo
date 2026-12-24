plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Variante per il video promozionale (-Pstilo.demo=true): app separata con contenuti di esempio.
// Senza la proprietà la build resta identica e il codice in src/demo non viene compilato.
val demo = providers.gradleProperty("stilo.demo").orNull == "true"

// Cartella con la chiave delle release (stilo.jks, stilo.lineage, password.txt), fuori dal repository:
// si indica con stilo.signing in ~/.gradle/gradle.properties. Senza, la release usa la chiave di debug.
val signing = providers.gradleProperty("stilo.signing").orNull.takeUnless { demo }

android {
    namespace = "com.matteo.stilo"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.matteo.stilo"
        minSdk = 29
        targetSdk = 36
        versionCode = 9
        versionName = "1.2.3"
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
            signingConfig = if (signing == null) signingConfigs.getByName("debug") else null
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

// Fino alla 1.2.1 Stilo era firmata con una chiave di debug. stilo.lineage dimostra ad Android che la chiave
// nuova la sostituisce, così l'aggiornamento si installa senza perdere le note. Gradle non lo sa fare: ci pensa apksigner.
if (signing != null) {
    val signRelease = tasks.register<JavaExec>("signRelease") {
        dependsOn("packageRelease")
        val apk = layout.buildDirectory.dir("outputs/apk/release").get()
        classpath(androidComponents.sdkComponents.sdkDirectory.map { it.file("build-tools/${android.buildToolsVersion}/lib/apksigner.jar") })
        mainClass = "com.android.apksigner.ApkSignerTool"
        args(
            "sign", "--ks", "$signing/stilo.jks", "--ks-pass", "file:$signing/password.txt",
            "--lineage", "$signing/stilo.lineage", "--rotation-min-sdk-version", "28",
            "--v1-signing-enabled", "false", "--v2-signing-enabled", "false",
            "--in", apk.file("app-release-unsigned.apk"), "--out", apk.file("app-release.apk"),
        )
    }
    tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(signRelease) }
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
