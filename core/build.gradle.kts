import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_1_8) }
}

// Android 8 only has what Java 8 had: anything newer must not compile, it would crash on older phones.
tasks.named<KotlinCompile>("compileKotlin") {
    compilerOptions { freeCompilerArgs.add("-Xjdk-release=1.8") }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    // -Pplato.replay=shot.png[@RRGGBB],... replays real screenshots through the analyzer.
    systemProperty("plato.replay", providers.gradleProperty("plato.replay").getOrElse(""))
    systemProperty("plato.out", providers.gradleProperty("plato.out").getOrElse(""))
    systemProperty("plato.grids", providers.gradleProperty("plato.grids").getOrElse(""))
    // -Pplato.skins=3000 checks more made-up boards than the usual 300.
    systemProperty("plato.skins", providers.gradleProperty("plato.skins").getOrElse(""))
    // -Pplato.show=yes prints what is misread in them.
    providers.gradleProperty("plato.show").orNull?.let { systemProperty("plato.show", it) }
    // -Pplato.words=shot.png,... replays real screenshots of the word game.
    systemProperty("plato.words", providers.gradleProperty("plato.words").getOrElse(""))
    // -Pplato.ocho=shot.png,... replays real screenshots of Ocho.
    systemProperty("plato.ocho", providers.gradleProperty("plato.ocho").getOrElse(""))
    // -Pplato.dominoes=shot.png,... replays real screenshots of dominoes.
    systemProperty("plato.dominoes", providers.gradleProperty("plato.dominoes").getOrElse(""))
    // -Pplato.chess=shot.png,... replays real screenshots of chess.
    systemProperty("plato.chess", providers.gradleProperty("plato.chess").getOrElse(""))
    // -Pplato.pool=shot.png,... replays real screenshots of billiards.
    systemProperty("plato.pool", providers.gradleProperty("plato.pool").getOrElse(""))
    // -Pplato.spell=shot.png,... replays real screenshots of Spelldown.
    systemProperty("plato.spell", providers.gradleProperty("plato.spell").getOrElse(""))
    testLogging { showStandardStreams = true }
}
