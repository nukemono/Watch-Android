plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "jp.solarwatch.diagnostic"
    compileSdk = 35
    defaultConfig { applicationId = "jp.solarwatch.diagnostic"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "0.1.0-dev" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
