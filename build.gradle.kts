plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.randombackground"
version = "1.0.0"

repositories {
    maven("https://maven.aliyun.com/repository/public")
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        local("E:/GoLand 2026.3")
    }
    implementation("com.github.gotson:webp-imageio:0.2.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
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
    // 启动时直接打开测试项目，触发 StartupActivity
    args = listOf("E:/desktop/repos/random-background-img-jetbrains-ide/testproject")
}
