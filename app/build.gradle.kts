plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.protobuf)
}

android {
    namespace = "com.cligga.cliggachat"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cligga.cliggachat"
        minSdk = 26
        targetSdk = 36

        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }

    // OPTIONAL: With the Kotlin Compose plugin, you typically don't need this.
    // If you keep it, ensure braces are correct.
    // composeOptions {
    //     kotlinCompilerExtensionVersion = "2.2.0"
    // }

    packaging {
        resources {
            excludes += "META-INF/INDEX.LIST"
            merges += "*/reference.conf"
            pickFirsts += "google/protobuf/**"
            pickFirsts += "META-INF/io.netty.versions.properties"
        }
    }
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:3.25.3"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
            }
        }
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Kotlin serialization library for converting objects to/from formats like JSON
    implementation(libs.kotlin.serialization)

    // Kotlin serialization library for converting objects to/from formats like JSON
    implementation(libs.kotlin.serialization)

    // Ktor libraries for network communication (TCP/UDP sockets)
    implementation(libs.ktor.network)
    implementation(libs.ktor.io)

    // Kotlin Coroutines for asynchronous programming
    implementation(libs.kotlinx.coroutines.core)
    // https://mvnrepository.com/artifact/de.mkammerer/argon2-jvm
    implementation("de.mkammerer:argon2-jvm:2.12")
    // https://mvnrepository.com/artifact/androidx.datastore/datastore
    implementation("androidx.datastore:datastore:1.1.7")
    // https://mvnrepository.com/artifact/com.google.protobuf/protobuf-javalite
    implementation("com.google.protobuf:protobuf-javalite:3.25.3")
    // https://mvnrepository.com/artifact/org.bouncycastle/bcprov-jdk18on
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    // https://mvnrepository.com/artifact/androidx.biometric/biometric
    implementation("androidx.biometric:biometric:1.2.0-alpha01")
    //for unit test
    testImplementation("io.mockk:mockk:1.13.14")
    //Coroutines Test, StateFlow, Flow, suspend fonksiyonlar ve coroutine tabanlı işlemleri kontrol edilebilir bir test ortamında senkron şekilde test etmeye yarar.
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    // Bouncy Castle library for cryptographic functionalities
    implementation(libs.bcprov.jdk18on)

    // Logging library for Android
    implementation(libs.timber)

    // Hilt for Android dependency injection
    implementation(libs.hilt.android)
    // Hilt annotation processor
    ksp(libs.hilt.compiler)

    // Jetpack Compose Navigation library
    implementation(libs.androidx.navigation.compose)
    // Hilt integration for Compose Navigation
    implementation(libs.androidx.hilt.navigation.compose)

    // Room Persistence Library for SQLite database runtime
    implementation(libs.androidx.room.runtime)
    // Kotlin extensions for Room
    implementation(libs.androidx.room.ktx)
    // Room annotation processor
    ksp(libs.androidx.room.compiler)
}
