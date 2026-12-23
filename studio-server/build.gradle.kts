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
