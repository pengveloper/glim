import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 공개판 "이음". 코드는 room 모듈(나만 쓰는 판)과 같이 쓰고, Edition.kt 와 이름·아이콘만 다릅니다.
android {
    namespace = "com.glim.ieum"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.glim.ieum"
        minSdk = 31
        targetSdk = 34
        versionCode = 11
        versionName = "1.5.0"
    }

    sourceSets {
        getByName("main") {
            java.srcDirs("../room/src/main/java", "src/edition/java")
        }
    }

    val keystore = System.getenv("GLIM_KEYSTORE")
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storeType = "PKCS12"
                storePassword = System.getenv("GLIM_KEYSTORE_PASSWORD")
                keyAlias = "glim"
                keyPassword = System.getenv("GLIM_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint { checkReleaseBuilds = false }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":kit"))
}
