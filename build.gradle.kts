import java.time.Duration

plugins {
    kotlin("jvm") version "2.4.21"
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(25)
}

tasks.test {
    useJUnitPlatform()
    // Backstop: a test stuck on a lock fails the build instead of hanging it.
    timeout.set(Duration.ofMinutes(5))
}
