plugins { id("com.android.application") }

// S1 Dash Switches (#1472): Wi-Fi, Bluetooth and hotspot on/off for S1 Dash. Its own small app because Android
// ignores those calls from apps built for newer versions (Wi-Fi: 29 and up, Bluetooth: 33 and up), and S1 Dash is.
android {
    namespace = "com.louij2.s1dash.switches"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.louij2.s1dash.switches"
        minSdk = 28
        //noinspection ExpiredTargetSdkVersion: the whole point, see above
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }
    // The same key as S1 Dash: the helper only answers apps signed with it.
    val keystore = System.getenv("S1DASH_KEYSTORE")
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("S1DASH_KEYSTORE_PASSWORD")
            keyAlias = "s1dash"
            keyPassword = System.getenv("S1DASH_KEYSTORE_PASSWORD")
        }
    }
    buildTypes { getByName("release") { isMinifyEnabled = false; if (keystore != null) signingConfig = signingConfigs.getByName("release") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { disable += "ExpiredTargetSdkVersion" }
}
