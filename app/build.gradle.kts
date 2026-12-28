plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "ru.easty.androidx.safepp"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "ru.easty.androidx.safepp"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        javaCompileOptions {
            annotationProcessorOptions {
                arguments["room.schemaLocation"] = file("schemas").absolutePath
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.bcprov)
    testImplementation(libs.junit)
    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)
    implementation(libs.sqlite)
    implementation(libs.sqlcipher)

    androidTestImplementation(libs.test.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
}
