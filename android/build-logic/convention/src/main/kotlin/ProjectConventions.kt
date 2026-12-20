import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.Lint
import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

internal const val COMPILE_SDK = 37
internal const val COMPILE_SDK_MINOR = 1
internal const val MIN_SDK = 28
internal const val TARGET_SDK = 35
private const val JVM_VERSION = 17

internal fun Project.configureKotlin() {
    extensions.configure<KotlinBaseExtension>("kotlin") {
        jvmToolchain(JVM_VERSION)
    }
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(JVM_VERSION.toString()))
        }
    }
}

internal fun Project.configureAndroid(android: CommonExtension) {
    android.apply {
        compileSdk = COMPILE_SDK
        compileSdkMinor = COMPILE_SDK_MINOR
        defaultConfig.minSdk = MIN_SDK
        compileOptions.sourceCompatibility = JavaVersion.toVersion(JVM_VERSION)
        compileOptions.targetCompatibility = JavaVersion.toVersion(JVM_VERSION)
        // The JVM tests here cover plain Kotlin over a few framework calls they never make.
        // Stubbing those keeps them off Robolectric.
        testOptions.unitTests.isReturnDefaultValues = true
        lint.configureShared(this@configureAndroid, checkDependencies = true)
    }
    configureKotlin()
    configureKotlinQuality()
}

internal fun Lint.configureShared(
    project: Project,
    checkDependencies: Boolean,
) {
    lintConfig = project.rootProject.file("lint.xml")
    project.file("lint-baseline.xml").takeIf { it.exists() }?.let { baseline = it }
    abortOnError = true
    warningsAsErrors = true
    this.checkDependencies = checkDependencies
}

internal fun Project.configureKotlinQuality() {
    pluginManager.apply("io.gitlab.arturbosch.detekt")
    pluginManager.apply("org.jetbrains.kotlinx.kover")
    extensions.configure<DetektExtension> {
        config.setFrom(rootProject.file("detekt.yml"))
        buildUponDefaultConfig = true
    }
    tasks.withType<Detekt>().configureEach {
        ignoreFailures = true
    }
}
