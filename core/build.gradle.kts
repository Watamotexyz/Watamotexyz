import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // -Pplato.replay=shot.png[@RRGGBB],... replays real screenshots through the analyzer.
    systemProperty("plato.replay", providers.gradleProperty("plato.replay").getOrElse(""))
    systemProperty("plato.out", providers.gradleProperty("plato.out").getOrElse(""))
    testLogging { showStandardStreams = true }
}
