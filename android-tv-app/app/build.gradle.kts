import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val mqttProps = Properties().apply {
    val propsFile = rootProject.file("mqtt.properties")
    if (propsFile.exists()) {
        propsFile.inputStream().use { load(it) }
    }
}

fun mqttProp(key: String, defaultValue: String): String {
    val value = mqttProps.getProperty(key)?.trim()
    return if (value.isNullOrEmpty()) defaultValue else value
}

fun escapeBuildConfig(value: String): String {
    return value.replace("\\", "\\\\").replace("\"", "\\\"")
}

android {
    namespace = "com.panasonictv.remote"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.panasonictv.remote"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField(
            "String",
            "DEFAULT_MQTT_HOST",
            "\"${escapeBuildConfig(mqttProp("MQTT_HOST", "TU_CLUSTER.ala.us-east-1.emqxsl.com"))}\""
        )
        buildConfigField(
            "int",
            "DEFAULT_MQTT_PORT",
            (mqttProp("MQTT_PORT", "8883").toIntOrNull() ?: 8883).toString()
        )
        buildConfigField(
            "String",
            "DEFAULT_MQTT_USER",
            "\"${escapeBuildConfig(mqttProp("MQTT_USER", "tv_alexa"))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_MQTT_PASS",
            "\"${escapeBuildConfig(mqttProp("MQTT_PASS", "TU_PASSWORD"))}\""
        )
        buildConfigField(
            "String",
            "DEFAULT_TOPIC_PREFIX",
            "\"${escapeBuildConfig(mqttProp("MQTT_TOPIC_PREFIX", "panasonic/tv"))}\""
        )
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.paho.mqttv3)
    implementation(libs.gson)

    testImplementation(libs.junit)
}
