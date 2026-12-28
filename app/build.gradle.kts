plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.poseforge"; compileSdk = 35
    defaultConfig { applicationId = "app.poseforge"; minSdk = 30; targetSdk = 35; versionCode = 3; versionName = "0.3" }
    androidResources { noCompress += "task" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("com.google.mediapipe:tasks-vision:0.10.14") }
