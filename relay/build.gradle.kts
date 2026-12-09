import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.glim.relay"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.glim.relay"
        minSdk = 31
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0"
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

    // 안경 쪽(hud)과 **같은 Note 파일**을 씁니다. 보내는 글꼴은 둘이 똑같아야 합니다.
    sourceSets["main"].java.srcDirs("src/main/java", "../hud/src/main/shared")

    lint {
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // 휴대폰에 시킬 일의 꼴(Deed)을 안경과 같은 자로 잽니다.
    implementation(project(":kit"))

    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")

    // 안경이 띄운 짝짓기 QR 을 찍습니다.
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
}
