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
    systemProperty("plato.grids", providers.gradleProperty("plato.grids").getOrElse(""))
    // -Pplato.four=positions.txt compares the "4 in a row" solver with exact scores.
    systemProperty("plato.four", providers.gradleProperty("plato.four").getOrElse(""))
    systemProperty("plato.nodes", providers.gradleProperty("plato.nodes").getOrElse(""))
    testLogging { showStandardStreams = true }
}
