plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.randombackground"
version = "1.0.0"

repositories {
    // Uncomment for faster downloads in mainland China:
    // maven("https://maven.aliyun.com/repository/public")
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Downloads the IDE automatically (cached in Gradle home).
        // Any 2025.2+ IDE works; IC is the smallest.
        create("IC", "2025.2")
        // Or point at a locally installed IDE to skip the download:
        // local("E:/GoLand 2026.3")
    }
    implementation("com.github.gotson:webp-imageio:0.2.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

intellijPlatform {
    pluginConfiguration {
        id = "com.randombackground"
        name = "Random Background Image"
        version = "1.0.0"
        ideaVersion {
            sinceBuild = "252"
        }
    }
}

tasks.named<org.jetbrains.intellij.platform.gradle.tasks.RunIdeTask>("runIde") {
    // Open a project directly so the startup activity fires on boot.
    // The directory only needs to exist; contents don't matter.
    val testProjectDir = rootDir.resolve(".sandbox-test")
    testProjectDir.mkdirs()
    args = listOf(testProjectDir.absolutePath)
}
