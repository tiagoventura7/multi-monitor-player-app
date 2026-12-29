plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tiagoventura.mmpapp"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tiagoventura.mmpapp"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Chave de testes partilhada: cada APK novo instala por cima do anterior.
    // Para publicar numa loja, usar uma chave privada própria.
    signingConfigs {
        create("beta") {
            storeFile = file("beta.keystore")
            storePassword = "mmp-beta"
            keyAlias = "beta"
            keyPassword = "mmp-beta"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("beta") }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("beta")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    // A app não usa bibliotecas externas: só os testes.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
