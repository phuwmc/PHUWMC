plugins {
    java
}

group = "com.phuwmc"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
}

// The exact Paper API build to compile against. Pin it so every build is repeatable.
// Pass -PpaperApi=26.3.build.<n>-stable to try another build.
val paperApi: String = (findProperty("paperApi") as String?) ?: "26.3.build.273-stable"

dependencies {
    // Provided by the server at runtime, so nothing is bundled into the jar.
    compileOnly("io.papermc.paper:paper-api:$paperApi")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:removal"))
}

tasks.processResources {
    filteringCharset = "UTF-8"
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.jar {
    archiveBaseName.set("PHUWMC-Core")
}
