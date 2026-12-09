import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

// 테스트 키는 local.properties(깃에 올라가지 않는 파일)에서 읽는다. 코드에는 절대 쓰지 않는다.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val duffelTestToken: String = localProps.getProperty("DUFFEL_TEST_TOKEN", "").trim()
val odsayApiKey: String = localProps.getProperty("ODSAY_API_KEY", "").trim()
val tossClientKey: String = localProps.getProperty("TOSS_CLIENT_KEY", "").trim()
val tossSecretKey: String = localProps.getProperty("TOSS_SECRET_KEY", "").trim()
// 토스페이먼츠도 테스트 키(API 개별 연동 키: test_ck_ / test_sk_)만 허용한다.
// 예시 문구(한글)나 공백이 섞이면 결제창이 '알 수 없는 에러'만 내므로 빌드 단계에서 막는다.
listOf("TOSS_CLIENT_KEY" to tossClientKey, "TOSS_SECRET_KEY" to tossSecretKey).forEach { (name, value) ->
    require(value.isEmpty() || Regex("^[A-Za-z0-9_]+$").matches(value)) {
        "$name 값에 영문·숫자·_ 외의 글자가 있어요. 예시 문구 대신 토스 개발자센터에서 복사한 실제 테스트 키를 넣어 주세요."
    }
}
require(tossClientKey.isEmpty() || tossClientKey.startsWith("test_ck_")) {
    "TOSS_CLIENT_KEY에는 test_ck_로 시작하는 테스트 클라이언트 키만 넣을 수 있어요."
}
require(tossSecretKey.isEmpty() || tossSecretKey.startsWith("test_sk_")) {
    "TOSS_SECRET_KEY에는 test_sk_로 시작하는 테스트 시크릿 키만 넣을 수 있어요."
}
// 실수로 실제(live) 키를 넣으면 빌드를 멈춘다. 앱에는 테스트 키만 넣어야 한다.
require(duffelTestToken.isEmpty() || duffelTestToken.startsWith("duffel_test_")) {
    "DUFFEL_TEST_TOKEN에는 duffel_test_로 시작하는 테스트 토큰만 넣을 수 있어요."
}

android {
    namespace = "com.cookandroid.travelmate"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.cookandroid.travelmate"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "DUFFEL_TEST_TOKEN", "\"$duffelTestToken\"")
        buildConfigField("String", "ODSAY_API_KEY", "\"$odsayApiKey\"")
        buildConfigField("String", "TOSS_CLIENT_KEY", "\"$tossClientKey\"")
        buildConfigField("String", "TOSS_SECRET_KEY", "\"$tossSecretKey\"")
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.ai)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.firebase.appcheck.debug)
    implementation(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}