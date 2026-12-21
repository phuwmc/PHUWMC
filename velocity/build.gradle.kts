plugins {
    java
}

group = "com.phuwmc"
// One version for both jars: the add-on is always the same version as the Core it was built with.
version = rootProject.version

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
}

val velocityApi = "3.4.0-SNAPSHOT"

dependencies {
    // Provided by the proxy at runtime (with Adventure and Gson), so nothing is bundled into the jar.
    compileOnly("com.velocitypowered:velocity-api:$velocityApi")
    testImplementation("com.velocitypowered:velocity-api:$velocityApi")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // Velocity runs on Java 21 and newer.
    options.release.set(21)
}

tasks.processResources {
    filteringCharset = "UTF-8"
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("velocity-plugin.json") {
        expand(props)
    }
}

tasks.jar {
    archiveBaseName.set("phuwmc-velocity")
}
