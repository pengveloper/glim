import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.glim.room"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.glim.room"
        // 로키드 글래스 2 의 YodaOS-Sprite 는 Android 12 / API 32 기반입니다.
        minSdk = 31
        targetSdk = 34
        versionCode = 16
        versionName = "0.12.0"
    }

    // 릴리스 서명 키는 저장소에 두지 않습니다. 릴리스 워크플로가 비밀값에서 임시 파일로 풀어 씁니다.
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

    // 나만 쓰는 판의 Edition.kt 는 따로 둡니다(공개판 ieum 모듈과 코드를 같이 쓰려고).
    sourceSets {
        getByName("main") { java.srcDirs("src/main/java", "src/edition/java") }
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

    lint {
        // 릴리스 빌드의 lint 는 이 빌드가 허락한 저장소가 주지 않는 도구를 더 받아 옵니다.
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // 렌즈 화면, 손짓, 머리 움직임, 소리, 카메라, 자리, 모델. 바깥 라이브러리는 쓰지 않습니다.
    implementation(project(":kit"))

    testImplementation("junit:junit:4.13.2")
}
