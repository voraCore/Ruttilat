import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("org.jetbrains.kotlin.plugin.compose")
}

val uploadKeystore = providers.environmentVariable("RUTTILAT_UPLOAD_KEYSTORE")
val uploadPassword = providers.environmentVariable("RUTTILAT_UPLOAD_STORE_PASSWORD")
val uploadAlias = providers.environmentVariable("RUTTILAT_UPLOAD_KEY_ALIAS")

val supportValues = Properties().apply {
    val file = rootProject.layout.projectDirectory.file("ruttilat-support.properties")
    providers.fileContents(file).asText.orNull?.let { load(it.reader()) }
}

val supportFields = listOf("BINANCE_ID", "REDOTPAY_ID", "PAYMENT_EMAIL")

fun supportLiteral(name: String): String {
    val value = supportValues.getProperty(name, "")
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t")
    return "\"$value\""
}

/** The second a file is built in. It is read while building, so a remembered configuration never repeats it. */
abstract class BuildMoment : ValueSource<String, ValueSourceParameters.None> {
    override fun obtain() = (System.currentTimeMillis() / 1000).toString()
}

/**
 * On x86 the compiler of Android 6 takes a number that is not set yet for equal to any other. Compose then never writes the first place
 * of a sheet and the app stops. The two holders that compare such numbers ask Float.compare instead, which is right everywhere.
 */
abstract class UnsetNumbers : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) = classData.className in setOf("androidx.compose.runtime.SnapshotMutableFloatStateImpl", "androidx.compose.runtime.SnapshotMutableDoubleStateImpl")
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor) = object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
        override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<String>?) =
            object : MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
                override fun visitInsn(opcode: Int) = when (opcode) {
                    Opcodes.FCMPL, Opcodes.FCMPG -> visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "compare", "(FF)I", false)
                    Opcodes.DCMPL, Opcodes.DCMPG -> visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "compare", "(DD)I", false)
                    else -> super.visitInsn(opcode)
                }
            }
    }
}
androidComponents.onVariants { it.instrumentation.transformClassesWith(UnsetNumbers::class.java, InstrumentationScope.ALL) {} }

// Two files of one version are told apart by this number.
androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    variant.manifestPlaceholders.put("build", providers.environmentVariable("RUTTILAT_BUILD").orElse(providers.of(BuildMoment::class) {}))
}

android {
    namespace = "com.ruttilat.studio"
    androidResources { localeFilters += listOf("ar", "en", "fr", "es", "ru") }
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ruttilat.studio"
        minSdk = 23
        vectorDrawables.useSupportLibrary = true
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        supportFields.forEach { field ->
            buildConfigField("String", "SUPPORT_$field", supportLiteral(field))
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("upload") {
            storeFile = uploadKeystore.orNull?.let(::file)
            storePassword = uploadPassword.orNull
            keyAlias = uploadAlias.orNull
            keyPassword = uploadPassword.orNull
            storeType = "PKCS12"
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            proguardFiles("old-android.pro")
            if (uploadKeystore.isPresent && uploadPassword.isPresent && uploadAlias.isPresent) {
                signingConfig = signingConfigs.getByName("upload")
            }
        }
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks.add("release")
        }
        // The same build under its own name and number, to try beside the installed app without touching what it keeps.
        create("trial") {
            initWith(getByName("release"))
            matchingFallbacks.add("release")
            applicationIdSuffix = ".trial"
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // Only the file published on the site replaces itself. Removing this block and the two folders removes the whole of it.
    buildTypes.getByName("release") {
        buildConfigField("String", "UPDATE_ADDRESS", "\"https://ruttilat.pages.dev/update.json\"")
    }
    sourceSets {
        getByName("release") { kotlin.directories += "src/update/java"; res.directories += "src/update/res"; manifest.srcFile("src/update/AndroidManifest.xml") }
        for (name in listOf("debug", "play", "trial")) getByName(name) { kotlin.directories += "src/noupdate/java" }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    constraints {
        implementation("com.google.guava:guava:33.7.2-android") {
            because("Includes the Android deserialization fix for CVE-2026-102554")
        }
    }
    implementation(libs.androidx.core.ktx)
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.media3:media3-transformer:1.10.0")
    implementation("androidx.media3:media3-ui:1.10.0")
    implementation("androidx.media3:media3-effect:1.10.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
