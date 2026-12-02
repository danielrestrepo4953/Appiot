import java.net.URI

plugins {
    alias(libs.plugins.android.application)
}

val departamentosApiUri = providers.gradleProperty("appiotDepartamentosUrl").orNull
    ?.takeIf { it.isNotBlank() }?.let(::URI)
require(departamentosApiUri == null || departamentosApiUri.let {
    it.scheme in setOf("http", "https") && it.host != null &&
        it.userInfo == null && it.fragment == null && it.query == null
}) { "appiotDepartamentosUrl debe ser una URL HTTP o HTTPS sin credenciales, consulta ni fragmento" }

val debugDepartamentosUrl = departamentosApiUri?.toASCIIString()
    ?: "http://100.26.70.56/departamentos.php"
val releaseDepartamentosUrl = departamentosApiUri?.takeIf { it.scheme == "https" }
    ?.toASCIIString().orEmpty()

android {
    namespace = "com.example.elitecybersecurityhub"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.elitecybersecurityhub"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            buildConfigField("String", "DEPARTAMENTOS_API_URL", "\"$debugDepartamentosUrl\"")
        }
        release {
            buildConfigField("String", "DEPARTAMENTOS_API_URL", "\"$releaseDepartamentosUrl\"")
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
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    implementation("com.airbnb.android:lottie:6.7.1")
    implementation("com.github.f0ris.sweetalert:library:1.6.2")
    implementation("com.github.chaosleung:pinview:1.4.3")
    implementation("com.google.android.material:material:1.11.0")
    implementation("com.android.volley:volley:1.2.1")

}
