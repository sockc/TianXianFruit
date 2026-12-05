plugins {
    kotlin("multiplatform") version "2.3.21"
}
kotlin {
    jvm()
    jvmToolchain(17)
    listOf(iosArm64(), iosX64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "TianXianSharedCore"
            isStatic = true
        }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
