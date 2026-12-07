import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin/JVM module: OPDS 1.x model and parser. No Android dependencies,
// so it can be unit-tested quickly on the JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    api(project(":formats"))
    // URL resolution (handles relative links, unicode and unescaped characters).
    api(libs.okhttp)
    // XmlPullParser API. Android ships its own implementation; on the JVM kxml2 provides it.
    compileOnly(libs.kxml2)

    testImplementation(libs.kxml2)
    testImplementation(libs.junit)
}
