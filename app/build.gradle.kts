plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.c2monitor"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.c2monitor"
        minSdk = 23
        targetSdk = 34
        versionCode = 1
        versionName = "1.0-beta"
        testInstrumentationRunner = "com.example.c2monitor.backup.BackupRegressionInstrumentation"
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }
}
