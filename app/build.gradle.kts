import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Flux Familia: la identificación del proyecto va en local.properties, fuera del repositorio público
val cloud = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "com.danilo.fluxiptv"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        targetSdk = 35
        versionCode = 32
        versionName = "0.32"
    }

    // Dos apps con el mismo código. Lo propio de cada una está aquí y en src/publica y src/familia.
    // La pública va sin las claves de la cuenta: esa parte no existe en ella.
    flavorDimensions += "edition"
    productFlavors {
        fun com.android.build.api.dsl.ApplicationProductFlavor.edition(family: Boolean, scheme: String, service: String, port: Int) {
            manifestPlaceholders["scheme"] = scheme
            buildConfigField("boolean", "FAMILY", "$family")
            buildConfigField("String", "SCHEME", "\"$scheme\"")
            buildConfigField("String", "SERVICE", "\"$service\"")
            buildConfigField("int", "PORT", "$port")     // y el siguiente: las dos pueden estar abiertas en la misma TV
            for ((name, prop) in listOf("FB_KEY" to "flux.fb.key", "FB_PROJECT" to "flux.fb.project", "GOOGLE_TV_ID" to "flux.google.id", "GOOGLE_TV_SECRET" to "flux.google.secret"))
                buildConfigField("String", name, "\"${if (family) cloud.getProperty(prop, "") else ""}\"")
        }
        create("publica") {
            applicationId = "com.danilo.fluxiptv2"
            isDefault = true
            edition(family = false, scheme = "flux2", service = "_flux2tv._tcp.", port = 8794)
        }
        create("familia") {
            applicationId = "com.danilo.fluxfamilia"
            edition(family = true, scheme = "fluxfamilia", service = "_fluxfamtv._tcp.", port = 8796)
        }
    }

    buildTypes {
        release {
            // Versión rápida para usar en la TV box (sin modo depuración).
            // R8 optimiza Compose y las librerías: la interfaz va bastante más fluida en la Mi Box.
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Para probar rápido: firma el release con la clave debug
            signingConfig = signingConfigs.getByName("debug")
        }
        // Solo para regenerar el perfil de precompilación (baseline-prof.txt): igual al release pero sin
        // ofuscar, así la lista de funciones usadas sale con sus nombres reales. Ver docs/perfil-precompilacion.md
        create("profiling") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")

    // Reproductor
    val media3 = "1.9.4"   // 1.9.x: la serie para la que está hecho el decodificador FFmpeg de Jellyfin
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // Decodificador FFmpeg (AC3, E-AC3, DTS, MP2…) compilado por Jellyfin
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")

    // Red, imágenes, base de datos
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0") // DNS alternativo (opcional)
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3") // generar códigos QR
    implementation("androidx.tvprovider:tvprovider:1.0.0") // fila de favoritos en el inicio de Android TV
    val room = "2.6.1"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    // Perfil de arranque: el código se precompila al instalar (abre y navega más rápido)
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
