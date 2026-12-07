// v3: model pieces are searched in app/model_parts and in the repository folder "model"
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.trafficvision"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.trafficvision.app"
        minSdk = 27
        targetSdk = 34
        versionCode = 1
        versionName = "0.2.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // Fixed debug key (committed on purpose) so every CI build is signed the same
    // and new builds install over old ones. Replace with a private key for any release.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // ONNX models are memory-mapped/read directly; do not compress them.
    androidResources { noCompress += listOf("onnx") }
    packaging { jniLibs.useLegacyPackaging = false }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.onnxruntime.android)
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.junit)
}

// ---------------------------------------------------------------------------------------------
// The two YOLO models (38 MB each, unchanged originals) are stored as <25 MB pieces in app/model_parts
// so the repository can be uploaded through the GitHub website. This task joins the pieces into
// src/main/assets/models before every build and verifies the SHA-256 of each result.
// ---------------------------------------------------------------------------------------------
val modelSha256 = mapOf(
    "yolo26s_coco.onnx" to "ef3f5e880e38593e54f3318f29409d7a9feeb748636b864acb11c19f0df930c7",
    "yolo11s_uvh26.onnx" to "148ffc69e9a4a30667909170c6c5d160cc11a71d4f14b5386ff6158c7bbf492a",
)

fun sha256Of(f: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    f.inputStream().use { i -> val buf = ByteArray(1 shl 20); while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
    return md.digest().joinToString("") { "%02x".format(it) }
}

val assembleModels = tasks.register("assembleModels") {
    // Looks for the model pieces in app/model_parts, then model/ and model_parts/ in the repository root.
    // Accepts both names: <model>.onnx.piece01.. and <model>.onnx.part1.. ; the first set that joins to the
    // exact original (SHA-256) is used.
    val searchDirs = listOf(
        projectDir.resolve("model_parts"),
        rootProject.projectDir.resolve("model"),
        rootProject.projectDir.resolve("model_parts"),
    )
    val outDir = projectDir.resolve("src/main/assets/models")
    doLast {
        outDir.mkdirs()
        for ((name, expected) in modelSha256) {
            val target = outDir.resolve(name)
            if (target.exists() && sha256Of(target) == expected) continue
            var done = false
            for (dir in searchDirs) for (kind in listOf("piece", "part")) {
                if (done) break
                val pat = Regex("^" + Regex.escape(name) + "\\." + kind + "(\\d+)$")
                val pieces = dir.listFiles().orEmpty().filter { pat.matches(it.name) }
                    .sortedBy { pat.matchEntire(it.name)!!.groupValues[1].toInt() }
                if (pieces.isEmpty()) continue
                val tmp = File(target.path + ".tmp")
                tmp.outputStream().use { o -> pieces.forEach { p -> p.inputStream().use { it.copyTo(o) } } }
                if (sha256Of(tmp) == expected) { target.delete(); tmp.renameTo(target); done = true } else tmp.delete()
            }
            if (!done) throw GradleException(
                "Could not build model $name from its pieces. Looked in: " + searchDirs.joinToString { it.path } +
                    ". Upload ${name}.part1 + part2 (or piece01..04) into the repository folder 'model' or 'app/model_parts'."
            )
        }
    }
}
tasks.named("preBuild") { dependsOn(assembleModels) }
