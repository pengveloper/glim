import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// 모든 Glim 앱이 같이 쓰는 뼈대. 렌즈 화면, 손짓, 머리 움직임, 소리, 카메라, 자리, 모델.
// 바깥 라이브러리를 하나도 쓰지 않습니다 — 앱이 작아지고, 안경에서 덜 먹습니다.
android {
    namespace = "com.glim.kit"
    compileSdk = 34

    defaultConfig { minSdk = 31 }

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
    testImplementation("junit:junit:4.13.2")
}
