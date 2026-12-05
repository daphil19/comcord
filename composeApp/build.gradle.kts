import dev.detekt.gradle.Detekt
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrLink
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsExec
import java.time.Duration

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

ktlint {
    version.set(libs.versions.ktlint)
    filter {
        exclude("**/build/**", "**/generated/**")
    }
}

dependencies {
    ktlintRuleset(libs.ktlint.compose)
}

detekt {
    buildUponDefaultConfig.set(true)
    config.setFrom(rootProject.layout.projectDirectory.file("config/detekt/detekt.yml"))
    // The default Detekt source roots omit KMP, including iOS and web sources.
    source.setFrom(provider { kotlin.sourceSets.map { it.kotlin.sourceDirectories } })
}

tasks.withType<Detekt>().configureEach {
    exclude("**/build/**", "**/generated/**")
}

tasks.named("check") {
    // KMP type-resolution tasks are available for JVM/Android, but aren't wired to check.
    dependsOn(tasks.withType<Detekt>())
}

val desktopMainClass = "dev.phillipslabs.comcord.MainKt"

@OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
kotlin {
    // toolchains are better than setting source/target compatibilities
    jvm {
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        mainRun {
            mainClass.set(desktopMainClass)
        }
    }
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )

    android {
        namespace = "dev.phillipslabs.comcord.shared"
        compileSdk {
            version =
                release(
                    libs.versions.android.compileSdk
                        .get()
                        .toInt(),
                ) {
                    minorApiLevel =
                        libs.versions.android.compileSdkMinor
                            .get()
                            .toInt()
                }
        }
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        androidResources.enable = true
        withHostTestBuilder {}
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(
        // we aren't using an intel mac, so no need for the iosx64 target for now
//        iosX64(),
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        // TODO build types?
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    js {
        browser()
        binaries.executable()
        useEsModules()
    }

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()

        val wasmLink = tasks.named<KotlinJsIrLink>("compileDevelopmentExecutableKotlinWasmJs")
        val wasmDirectory = wasmLink.flatMap { it.destinationDirectory }
        val validateWasmDevelopment =
            NodeJsExec.register(compilations.getByName("main"), "validateWasmDevelopment") {
                group = "verification"
                description = "Validates the linked application Wasm binary with the Kotlin-managed Node runtime."
                sourceMapStackTraces = false
                inputFileProperty.set(rootProject.layout.projectDirectory.file("scripts/validate-wasm.mjs"))
                inputs.dir(wasmDirectory).withPathSensitivity(PathSensitivity.RELATIVE)
                doFirst {
                    setArgs(listOf(wasmDirectory.get().asFile.absolutePath))
                }
            }
        tasks.named("check") {
            dependsOn(validateWasmDevelopment)
        }
        tasks.named("wasmJsBrowserDevelopmentRun") {
            dependsOn(validateWasmDevelopment)
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Align Messenger's transitive Ktor modules with Comcord's engines.
            implementation(project.dependencies.platform("io.ktor:ktor-bom:${messengerLibs.versions.ktor.get()}"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.runtime.compose)

            implementation(libs.trixnity.messenger)
            implementation(messengerLibs.decompose)
            implementation(messengerLibs.decompose.extensions)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(messengerLibs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.compose.ui.test.junit4)
            implementation(libs.kotlin.test.junit)
        }
        androidMain.dependencies {
            implementation(messengerLibs.ktor.client.okhttp)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.androidx.activity.compose)
        }
        jvmMain.dependencies {
            implementation(messengerLibs.ktor.client.okhttp)
            implementation(messengerLibs.kotlinx.coroutines.swing)
        }
        webMain.dependencies {
            // webpack.config.d/trixnity.js explicitly imports this custom production minifier.
            // Keep it declared directly; remove it with that configuration if default
            // minification is verified to produce working bundles in acceptable build time.
            npmDev("terser-webpack-plugin", libs.versions.terserWebpackPlugin.get())
//            implementation(npm("copy-webpack-plugin", libs.versions.copyWebpackPlugin.get()))
            implementation(project.dependencies.platform(messengerLibs.kotlin.wrappers.bom))
            implementation(messengerLibs.kotlin.browser)
        }
    }
}

compose.desktop {
    application {
        mainClass = desktopMainClass

        buildTypes.release.proguard {
            isEnabled.set(false)
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Comcord"
            packageVersion = "1.0.0"
        }
    }
}

// Keep the ticket's existing debug-build command working after the AGP 9 split.
tasks.register("assembleDebug") {
    group = "build"
    dependsOn(":androidApp:assembleDebug")
}

// Container smoke tests are explicit so fast JVM/common tests work without Docker.
val jvmTest =
    tasks.named<Test>("jvmTest") {
        exclude("**/*SmokeTest.class")
    }
tasks.register<Test>("matrixSmokeTest") {
    group = "verification"
    description = "Runs the Trixnity adapter against a test-managed Synapse container (requires Docker)."
    testClassesDirs = jvmTest.get().testClassesDirs
    classpath = jvmTest.get().classpath
    include("**/*SmokeTest.class")
    if (providers.gradleProperty("matrixWorkflowsOnly").orNull == "true") {
        // CI follows production workflows as new classes land; experiments remain explicit runs.
        exclude("**/*GateSmokeTest.class", "**/PlatformGateHostSmokeTest.class")
    }
    outputs.upToDateWhen { false }
    timeout.set(Duration.ofMinutes(10))
}

// Experimental #23 launchers are opt-in and never enter ordinary production builds.
if (providers.gradleProperty("messengerGate").isPresent) {
    kotlin.sourceSets {
        commonMain.get().kotlin.srcDir("src/messengerGateMain/kotlin")
        configureEach {
            when (name) {
                "webMain" -> kotlin.setSrcDirs(listOf("src/messengerGateWebMain/kotlin"))
                "iosMain" -> kotlin.setSrcDirs(listOf("src/messengerGateIosMain/kotlin"))
            }
        }
    }
}
