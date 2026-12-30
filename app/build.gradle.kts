plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val props: Map<String,String> = rootProject.file("local.properties").takeIf{it.exists()}?.readLines()?.mapNotNull{val t=it.trim(); if(t.isEmpty()||t.startsWith("#")||!t.contains('=')) null else t.substringBefore('=').trim() to t.substringAfter('=').trim()}?.toMap() ?: emptyMap()
val store = props["jibo.storeFile"]; val passFile = props["jibo.storePasswordFile"]; val alias = props["jibo.keyAlias"] ?: "jibo-release"
android {
    namespace = "com.haodaer.cinema.a"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.haodaer.cinema.a"
        minSdk = 26; targetSdk = 34
        versionCode = 5; versionName = "0.1.4"
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs { create("release") {
        if (store != null && passFile != null) {
            storeFile = file(store); val p = file(passFile).readText().trim()
            storePassword = p; keyAlias = alias; keyPassword = p
        }
    } }
    buildTypes {
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("release") }
        debug { isMinifyEnabled = false }
    }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.4.6" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}
dependencies {
    val bom = platform("androidx.compose:compose-bom:2023.10.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.8.1")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.media3:media3-exoplayer:1.2.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.2.0")
    implementation("androidx.media3:media3-ui:1.2.0")
    implementation("androidx.media3:media3-common:1.2.0")
    implementation("io.coil-kt:coil-compose:2.5.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(files("libs/jsoup-1.17.2.jar"))
    implementation("io.github.blankyn:ijkplayer-java:0.0.16")
    implementation("io.github.blankyn:ijkplayer-ex_so:0.0.16")
}
