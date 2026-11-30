import java.util.Properties
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
}

val localAppProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val publicBackendUrl = providers.gradleProperty("POSE_GEMINI_BASE_URL")
    .orElse(providers.environmentVariable("POSE_GEMINI_BASE_URL"))
    .getOrElse(localAppProperties.getProperty("pose.geminiBaseUrl", ""))
    .trim().trimEnd('/')
if (publicBackendUrl.isNotEmpty()) {
    val uri = URI(publicBackendUrl)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
        uri.rawQuery == null && uri.fragment == null) {
        "POSE_GEMINI_BASE_URL must be an HTTPS base URL without credentials, query or fragment."
    }
}

android {
    namespace = "com.pose.optimizer"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.pose.optimizer.publicsample"
        minSdk = 24
        targetSdk = 37
        versionCode = 5
        versionName = "1.0.4-public"
        buildConfigField("String", "GEMINI_BASE_URL", "\"${publicBackendUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    sourceSets.getByName("androidTest").assets.srcDir("src/test/resources")

    testOptions.unitTests.isIncludeAndroidResources = true

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        noCompress += listOf("tflite", "task", "onnx", "json")
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.material)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mediapipe.tasks.vision)
    implementation(libs.onnxruntime.android)
    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.16.1")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
