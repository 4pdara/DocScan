import java.security.MessageDigest
import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}

val camScannerNativeDir = providers.gradleProperty("camScannerNativeDir").orNull
val camScannerNative = camScannerNativeDir != null
val universalPreview = providers.gradleProperty("universalPreview").orNull?.toBooleanStrict() ?: false
require(!universalPreview || camScannerNative) { "Universal preview requires the optional ARM64 research input" }
val standaloneNativePreview = providers.gradleProperty("standaloneNativePreview").orNull?.toBooleanStrict() ?: false
require(!standaloneNativePreview || camScannerNative) { "Standalone Native preview requires camScannerNativeDir" }
// Public phone release: original code and licensed components only, under its own package and signing identity.
val phoneRelease = providers.gradleProperty("phoneRelease").orNull?.toBooleanStrict() ?: false
// The APK published for phones carries only ARM libraries (32 and 64 bit: every Android 8+ phone). The Intel copies
// are needed only by the x86 emulators that test each release, which install a separate universal build.
val armOnly = providers.gradleProperty("armOnly").orNull?.toBooleanStrict() ?: false
require(!phoneRelease || !camScannerNative) { "The public phone release never bundles the optional research engine" }
if (camScannerNative) {
    val expected = mapOf(
        "libopencv.so" to "9df94cd8f94f0f6818ce700104b6337259c7c95eb95cd98552d27105d5d8320a",
        "libncnn.so" to "b1841e5a3ea32d7120bbd0cd53e9609c2181441414a961d55fd0c422c11e1dc0",
        "libMNN.so" to "e03bbcbc0f26b7f2753a2284580b0feab1ac92a629f138fd214c8a5a12f049e9",
        "libCVNN.so" to "81634fe554a8622eb238dca6a200c18c3e95730fe24474302f809ade12277ddd",
        "libmagicenhancer.so" to "4fecd50628352cc4d88fba220ee1059e8104857166014f8b5d6e8a13e9c92599",
        "libimageprocessor.so" to "0ccf18b6323ff23a076dc860dcd76e84097d031427ab056b52a4c7d8ffa28353"
    )
    expected.forEach { (name, digest) ->
        val library = file("$camScannerNativeDir/arm64-v8a/$name")
        require(library.isFile) { "Missing research engine library: $name" }
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(library.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
        require(actual == digest) { "Unexpected research engine library: $name" }
    }
}

android {
    namespace = "com.docscan.rebuild"
    compileSdk = 36
    defaultConfig {
        applicationId = when {
            phoneRelease -> "com.docscan.rebuild.scanner"
            standaloneNativePreview -> "com.docscan.rebuild.csnative.preview"
            camScannerNative -> "com.docscan.rebuild.csnative"
            else -> "com.docscan.rebuild"
        }
        buildConfigField("boolean", "CAMSCANNER_NATIVE", camScannerNative.toString())
        buildConfigField("boolean", "UNIVERSAL_PREVIEW", universalPreview.toString())
        manifestPlaceholders["docscanAppLabel"] = when {
            phoneRelease -> "@string/release_app_name"
            standaloneNativePreview -> "@string/native_preview_app_name"
            camScannerNative -> "@string/native_app_name"
            else -> "@string/app_name"
        }
        minSdk = 26
        targetSdk = 36
        versionCode = 44
        versionName = when {
            phoneRelease -> "1.4.2"
            universalPreview -> "1.4.2-universal-preview"
            camScannerNative -> "1.4.2-native-preview"
            else -> "1.4.2-preview"
        }
        testInstrumentationRunner = "com.docscan.rebuild.LocaleTestRunner"
        ndk {
            abiFilters += when {
                camScannerNative && !universalPreview -> listOf("arm64-v8a")
                armOnly -> listOf("arm64-v8a", "armeabi-v7a")
                else -> listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            }
        }
        javaCompileOptions { annotationProcessorOptions { arguments["room.schemaLocation"] = "$projectDir/schemas" } }
    }
    // Phone releases from 0.2.1 on are signed with one persistent key so each version installs over the previous one.
    // CI supplies it; local builds keep the standard debug key.
    System.getenv("SCANNER_KEYSTORE")?.takeIf { phoneRelease && it.isNotBlank() }?.let { keystore ->
        signingConfigs.getByName("debug") {
            storeFile = file(keystore); storeType = "pkcs12"
            storePassword = requireNotNull(System.getenv("SCANNER_KEYSTORE_PASSWORD")); keyAlias = "docscan-scanner"
            keyPassword = storePassword
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    if (camScannerNative) sourceSets.getByName("main").jniLibs.srcDir(requireNotNull(camScannerNativeDir))
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Compressed libraries extracted at install time, the packaging the owner's phone accepted in 0.1.7.1.
        if (universalPreview || phoneRelease) jniLibs.useLegacyPackaging = true
    }
    testOptions { animationsDisabled = true }
    lint { abortOnError = true }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.runtime:runtime:1.9.5")
    implementation("androidx.compose.runtime:runtime-saveable:1.9.5")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    kapt("androidx.room:room-compiler:2.8.3")
    implementation("androidx.camera:camera-camera2:1.5.1")
    implementation("androidx.camera:camera-lifecycle:1.5.1")
    implementation("androidx.camera:camera-view:1.5.1")
    implementation("org.opencv:opencv:4.12.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // QR codes and barcodes (Apache-2.0, pure Java).
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}



// Public Apache-2.0 OCR language data are verified and generated outside Git.
// Hebrew: HeOCR P-hist MEASURED v1.1 (a fine-tune of Rivok Full for printed Hebrew), pinned to a commit. Measured on
// 38 pages of printed Hebrew books (pesher test set, 1,083 lines): 4.99% character errors, against 24.2% for the
// tessdata_fast heb model it replaces (32.5% vs 7.52% with eng added). English: tessdata_fast, unchanged.
val ocrAssets = layout.buildDirectory.dir("generated/ocr-assets")
val prepareOcrAssets by tasks.registering {
    val revision = "87416418657359cb625c412a48b6e1d6d41c29bd"
    val heocr = "https://huggingface.co/HeOCR/heocr-p-hist-measured/resolve/dffe34fd9813ad830993b3ce79cc545d616730af/phist_v2.traineddata"
    val models = mapOf(
        "heocr_phist" to (heocr to "d30f49a830390e90177240b55515c3ba4cd2646250dc34799bc2b4963f3fddd8"),
        "eng" to ("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/$revision/eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"))
    inputs.property("models", models.mapValues { it.value.toList() })
    outputs.dir(ocrAssets)
    doLast {
        val target = ocrAssets.get().dir("tessdata").asFile.apply { mkdirs() }
        target.listFiles()?.filter { it.name.removeSuffix(".traineddata") !in models }?.forEach { it.delete() }
        models.forEach { (language, source) ->
            val (url, expected) = source
            val file = target.resolve("$language.traineddata")
            fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
            if (!file.isFile || digest(file.readBytes()) != expected) {
                val connection = URI(url).toURL().openConnection()
                connection.connectTimeout = 30000; connection.readTimeout = 60000
                val bytes = connection.getInputStream().use { it.readBytes() }
                check(digest(bytes) == expected) { "OCR model digest mismatch: $language" }
                file.writeBytes(bytes)
            }
        }
    }
}
android.sourceSets.getByName("main").assets.srcDir(ocrAssets)
tasks.named("preBuild").configure { dependsOn(prepareOcrAssets) }

// DocScan's own page network (tools/pagenet): trained in this project and kept in the assets; the build checks that
// the file is the one measured (docs/RELEASE_1.3.6_HE.md).
val checkPageNet by tasks.registering {
    val model = file("src/main/assets/pagenet/pagenet-v1.onnx")
    val expected = "68c625917d7c95af6aa8e0306570436a690644b70d6d0eb225d8916faa591951"
    inputs.file(model); inputs.property("digest", expected)
    doLast {
        val actual = MessageDigest.getInstance("SHA-256").digest(model.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(actual == expected) { "Page network digest mismatch: $actual" }
    }
}
tasks.named("preBuild").configure { dependsOn(checkPageNet) }
