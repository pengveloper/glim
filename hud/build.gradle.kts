import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.glim.hud"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.glim.hud"
        minSdk = 31
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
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

    testOptions {
        unitTests.isReturnDefaultValues = false
    }

    // Note 는 휴대폰 쪽(relay)과 **같은 파일**을 씁니다. 베껴 두면 글꼴이 어긋나
    // 어느 날 알림이 안 뜨는데 까닭을 못 찾습니다.
    sourceSets["main"].java.srcDirs("src/main/java", "src/main/shared")

    lint {
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":kit"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")

    testImplementation("junit:junit:4.13.2")
}
