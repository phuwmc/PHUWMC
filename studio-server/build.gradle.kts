plugins {
    java
}

group = "com.phuwmc"
// One version for everything built from this repository.
version = rootProject.version

repositories {
    mavenCentral()
}

dependencies {
    // The same database driver the Core uses, so both speak to MySQL and MariaDB alike.
    implementation("org.mariadb.jdbc:mariadb-java-client:3.4.1")
    implementation("com.google.code.gson:gson:2.11.0")
    // Settings files are checked before they are published: a file with a mistake never reaches a server.
    implementation("org.yaml:snakeyaml:2.3")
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
}

// One file to run: java -jar phuwmc-studio-<version>.jar (its libraries are inside it).
tasks.jar {
    archiveBaseName.set("phuwmc-studio")
    manifest { attributes["Main-Class"] = "com.phuwmc.studio.StudioServer" }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({ configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class")
    }
}

// The Studio's pages (studio-web, React) are built with npm and packed into the jar under web/, so the one
// program serves both the pages and /api.
val web = rootProject.file("studio-web")
val webBuild by tasks.registering(Exec::class) {
    workingDir = web
    commandLine("sh", "-c", "npm ci --no-audit --no-fund && npm run build")
    inputs.files(fileTree(web) { exclude("node_modules", "dist") })
    // The settings files give the Configuration centre its descriptions and default values.
    inputs.files(fileTree(rootProject.file("src/main/resources")) { include("*.yml", "games/*.yml") })
    // The pictures of the resource pack, for the page with the ranks and tags.
    inputs.files(fileTree(rootProject.file("pack/pictures")))
    outputs.dir(web.resolve("dist"))
}
tasks.processResources {
    from(webBuild) { into("web") }
    // The ranks and tags on the player card for Discord are the resource pack's own pictures.
    from(rootProject.file("pack/pictures")) { include("*.png"); into("pictures") }
}
