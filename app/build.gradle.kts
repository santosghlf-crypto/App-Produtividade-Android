plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.pessoal.produtividade"
    compileSdk = 35
    defaultConfig { applicationId = "app.pessoal.produtividade"; minSdk = 26; targetSdk = 34; versionCode = 8; versionName = "1.7.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildTypes { release { isMinifyEnabled = false } }
}

dependencies { testImplementation("junit:junit:4.13.2") }
