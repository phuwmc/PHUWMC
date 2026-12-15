plugins {
    java
}

group = "com.phuwmc"
version = "2.11.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
    // PlaceholderAPI (optional at runtime: PHUWMC only uses it when the plugin is installed).
    maven("https://repo.extendedclip.com/releases/") {
        name = "placeholderapi"
    }
}

// The exact Paper API build to compile against. Pin it so every build is repeatable.
// Pass -PpaperApi=26.3.build.<n>-stable to try another build.
val paperApi: String = (findProperty("paperApi") as String?) ?: "26.3.build.273-stable"

// Stand-ins for the few classes PHUWMC calls in WorldGuard/WorldEdit and nightcore (src/stubs/java).
// They are only compiled against, never put in the jar: when those plugins are installed their real
// classes are used, and when they aren't PHUWMC never touches them. This keeps both optional with no
// extra download at build time.
sourceSets {
    create("stubs") {
        java.srcDir("src/stubs/java")
    }
}

dependencies {
    // Provided by the server at runtime, so nothing is bundled into the jar.
    compileOnly("io.papermc.paper:paper-api:$paperApi")
    compileOnly("me.clip:placeholderapi:2.11.6")
    "stubsCompileOnly"("io.papermc.paper:paper-api:$paperApi")
    compileOnly(sourceSets["stubs"].output)
    // Tests check the nightcore currency against the stand-in interface.
    testImplementation(sourceSets["stubs"].output)

    // Tests only (never in the plugin jar): the animator must match the Studio's preview.
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.google.code.gson:gson:2.11.0")
    // Adventure/MiniMessage and Bukkit's YAML for text and config tests (never bundled).
    testImplementation("io.papermc.paper:paper-api:$paperApi")
    // The plugin gets SQLite from Paper's library loader (plugin.yml "libraries"); tests use it directly.
    testImplementation("org.xerial:sqlite-jdbc:3.47.1.0")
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
    archiveBaseName.set("phuwmc-core")
}

