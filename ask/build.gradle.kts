import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.glim.ask"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.glim.ask"
        // 로키드 글래스 2 의 YodaOS-Sprite 는 Android 12 / API 32 기반입니다.
        // 1세대도 같은 자리라 31 로 두어 둘 다 설치됩니다.
        minSdk = 31
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    // 릴리스 서명 키는 저장소에 두지 않습니다. 릴리스 워크플로가 비밀값에서 임시 파일로 풀어 씁니다.
    // 처음 설치부터 같은 키를 써야 다음 버전이 설정을 지우지 않고 덮입니다.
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

    // 모델에 붙는 자리(설정 QR, 스트리밍, 금고, 카메라)는 확대·읽기(read)와 **같은 파일**을
    // 씁니다. 두 앱이 같은 설정 QR 을 읽고 같은 주소로 가야 하므로 베껴 두면 안 됩니다.
    sourceSets["main"].java.srcDirs("src/main/java", "src/main/shared")

    testOptions {
        // org.json 은 안드로이드에 들어 있어 JVM 시험에서는 비어 있습니다.
        // 아래에서 진짜 구현을 넣어 주므로 이 값은 켜지 않습니다.
        unitTests.isReturnDefaultValues = false
    }

    lint {
        // 릴리스 빌드의 lint 는 이 빌드가 허락한 저장소가 주지 않는 도구를 더 받아 옵니다.
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":kit"))
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.2")

    // 안경 카메라: 한 장 찍기와 설정 QR 읽기.
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")

    // 설정 QR. 안경에 키보드가 없어서 주소와 키가 이 길로 들어옵니다.
    implementation("com.google.zxing:core:3.5.3")

    // 모델 키를 기기 금고에 넣어 둡니다. 금고를 못 쓰는 기기에서는 Vault 가 알아서 물러섭니다.
    implementation("androidx.security:security-crypto:1.0.0")

    testImplementation("junit:junit:4.13.2")
    // 안드로이드의 org.json 은 JVM 시험에서 비어 있으므로 진짜 구현을 넣습니다.
    testImplementation("org.json:json:20240303")
}
