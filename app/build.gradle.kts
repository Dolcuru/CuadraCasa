plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.google.services)
    alias(libs.plugins.dev.detekt)
    alias(libs.plugins.kotlinx.kover)
}

// Lectura directa línea por línea para tolerar rutas Windows con "\" sin escape en local.properties
val localSigningProps: Map<String, String> = buildMap {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.readLines(Charsets.UTF_8).forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) return@forEach
            val idx = trimmed.indexOf('=')
            if (idx > 0) {
                val key = trimmed.substring(0, idx).trim()
                val value = trimmed.substring(idx + 1).trim()
                put(key, value)
            }
        }
    }
}

val releaseStoreFilePath = localSigningProps["RELEASE_STORE_FILE"]
    ?.replace("\\\\", "\\")
    ?.replace("\\:", ":")
    .orEmpty()
val releaseStorePassword = localSigningProps["RELEASE_STORE_PASSWORD"].orEmpty()
val releaseKeyAlias = localSigningProps["RELEASE_KEY_ALIAS"].orEmpty()
val releaseKeyPassword = localSigningProps["RELEASE_KEY_PASSWORD"].orEmpty()
val hasReleaseSigning = releaseStoreFilePath.isNotEmpty() &&
    releaseStorePassword.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPassword.isNotEmpty() &&
    file(releaseStoreFilePath).isFile

android {
    namespace = "cl.cuadracasa.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "cl.cuadracasa.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 31
        versionName = "2.8.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "ALLOW_BENCHMARK_SEED", "false")
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
        }
        create("direct") {
            dimension = "distribution"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            optimization {
                enable = true
            }
            proguardFiles("proguard-rules.pro")
        }
        create("nonMinifiedRelease") {
            optimization {
                enable = false
            }
            buildConfigField("boolean", "ALLOW_BENCHMARK_SEED", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    @Suppress("UnstableApiUsage")
    androidResources {
        localeFilters += listOf("es")
        // Excluir CMaps CJK de pdfbox-android (~1.25 MB comprimidos / ~3.2 MB sin comprimir)
        // manteniendo Identity-H, Identity-V, afm/, glyphlist/, ttf/, unicode/ y text/.
        ignoreAssetsPattern =
            "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~" +
            ":!UniCNS-*:!UniGB-*:!UniJIS-*:!UniKS-*" +
            ":!Adobe-Japan*:!Adobe-CNS*:!Adobe-GB*:!Adobe-Korea*" +
            ":!GBK*:!GBpc-*:!GB-EUC-*:!HKscs-*:!KSC*:!CNS-*:!ETen*:!B5pc-*" +
            ":!83pv-*:!90ms-*:!90msp-*:!90pv-*:!Add-RKSJ-*:!Ext-RKSJ-*:!EUC-H:!EUC-V:!H:!V"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,INDEX.LIST}"
            excludes += "/META-INF/NOTICE*"
            // Tablas post-cuánticas (Picnic/SIKE, ~4 MB) y mensajes X.509 no usados por PDFBox
            excludes += "/org/bouncycastle/pqc/**"
            excludes += "/org/bouncycastle/x509/**"
            // Metadatos kotlin_builtins innecesarios sin kotlin-reflect y guarda de keystores
            excludes += "**/*.kotlin_builtins"
            excludes += "**/*.p12"
            excludes += "**/*.jks"
        }
    }

    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("stability_config.conf"))
    if (providers.gradleProperty("composeCompilerReports").orNull == "true") {
        val outDir = layout.buildDirectory.dir("compose_compiler")
        reportsDestination.set(outDir)
        metricsDestination.set(outDir)
    }
}

baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
    warnings {
        maxAgpVersion = false
    }
}

configurations.all {
    // Aplicar guava:31.1-android al classpath de la app sin afectar a los procesadores
    // KSP/AnnotationProcessor de Hilt (que requieren com.google.common.collect.Streams de Guava JRE).
    val isProcessorConfig = name.contains("ksp", ignoreCase = true) ||
        name.contains("Processor", ignoreCase = true) ||
        name.contains("kapt", ignoreCase = true)
    if (!isProcessorConfig) {
        resolutionStrategy {
            force("com.google.guava:guava:31.1-android")
            force("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.adaptive)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.pdfbox.android)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)

    // Hilt + Hilt Work (ambos procesadores KSP obligatorios para @HiltWorker en runtime)
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.androidx.hilt.compiler)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Room con KSP
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore Preferences
    implementation(libs.androidx.datastore.preferences)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Google Play Services Auth (Identity.getAuthorizationClient)
    implementation(libs.play.services.auth)

    // Lectura local de boletas: Gemini Nano (on-device) + OCR Play Services como respaldo universal
    implementation(libs.mlkit.genai.prompt)
    ksp(libs.mlkit.genai.schema.compiler)
    implementation(libs.play.services.mlkit.text.recognition)

    // Widget de inicio con Jetpack Glance
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Analítica anónima mínima de embudo (sin AD_ID, SSAID ni datos financieros)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}

val ktlint: Configuration = configurations.create("ktlint")

dependencies {
    ktlint(libs.ktlint.cli) {
        attributes {
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        }
    }
}

tasks.register<JavaExec>("ktlintCheck") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Verifica el estilo Kotlin (JetBrains / Android) con ktlint."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(
        "--editorconfig=${rootProject.file(".editorconfig").absolutePath}",
        "src",
        "!**/*.kts"
    )
}

tasks.register<JavaExec>("ktlintFormat") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Formatea automáticamente el código Kotlin con ktlint."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    args(
        "-F",
        "--editorconfig=${rootProject.file(".editorconfig").absolutePath}",
        "src",
        "!**/*.kts"
    )
}

detekt {
    buildUponDefaultConfig.set(true)
    parallel.set(true)
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    baseline.set(rootProject.file("config/detekt/baseline.xml"))
}

tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    baseline.set(rootProject.file("config/detekt/baseline.xml"))
}

kover {
    currentProject {
        copyVariant("domainLogic", "playDebug")
    }
    reports {
        filters {
            excludes {
                androidGeneratedClasses()
                annotatedBy("androidx.compose.ui.tooling.preview.Preview")
                classes(
                    "*_Factory",
                    "*_Factory$*",
                    "*_MembersInjector",
                    "*_Impl",
                    "*_Impl$*",
                    "*_HiltModules*",
                    "Hilt_*",
                    "dagger.hilt.internal.*",
                    "*ComposableSingletons*",
                    "cl.cuadracasa.app.ui.theme.CuadraCasaIcons*",
                    "cl.cuadracasa.app.ui.theme.CuadraCasaPreviewMatrix*",
                    "hilt_aggregated_deps.*"
                )
            }
        }
        variant("playDebug") {
            verify {
                rule("App overall line coverage floor") {
                    minBound(25)
                }
            }
        }
        variant("domainLogic") {
            filtersAppend {
                includes {
                    packages(
                        "cl.cuadracasa.app.domain.logic",
                        "cl.cuadracasa.app.domain.logic.*"
                    )
                }
            }
            verify {
                rule("Domain logic line coverage floor") {
                    minBound(87)
                }
            }
        }
    }
}

abstract class R8SerialService : BuildService<BuildServiceParameters.None>

val r8SerialService = gradle.sharedServices.registerIfAbsent(
    "r8Serial",
    R8SerialService::class.java
) {
    maxParallelUsages.set(1)
}

// Serializa tareas minify*WithR8 para evitar GC thrashing cuando se piden varios flavors a la vez.
tasks.matching { it.name.startsWith("minify") && it.name.endsWith("WithR8") }.configureEach {
    usesService(r8SerialService)
}
