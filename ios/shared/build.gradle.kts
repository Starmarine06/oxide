plugins {
    kotlin("multiplatform") version "2.3.10"
    kotlin("plugin.serialization") version "2.3.10"
}

kotlin {
    // The phone, and the simulator that the build takes its pictures in.
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    jvm() // only to compile and test the shared code without a Mac

    sourceSets {
        commonMain.dependencies {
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
