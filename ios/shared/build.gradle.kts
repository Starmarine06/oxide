plugins {
    kotlin("multiplatform") version "2.3.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.10"
    id("org.jetbrains.compose") version "1.12.2"
    kotlin("plugin.serialization") version "2.3.10"
}

kotlin {
    iosArm64 {
        binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    jvm() // only to compile and test the shared code without a Mac

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation("com.materialkolor:material-kolor:4.1.1")
            implementation("io.coil-kt.coil3:coil-compose:3.3.0")
            implementation("io.coil-kt.coil3:coil-network-ktor3:3.3.0")
            implementation("io.ktor:ktor-client-core:3.4.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
        }
        iosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:3.4.0")
        }
        jvmMain.dependencies {
            implementation("io.ktor:ktor-client-cio:3.4.0")
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
