import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.Lint
import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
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
        // Framework calls that plain JVM tests reach but do not exercise return defaults instead
        // of throwing. :app's Robolectric tests run a real framework and are unaffected.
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
    // Detekt's default is main and test only; the debug receiver runs root commands, and test
    // fixtures are code too. Directories a module lacks are ignored.
    val sources =
        listOf("main", "debug", "test", "testFixtures").flatMap { listOf("src/$it/java", "src/$it/kotlin") }
    extensions.configure<DetektExtension> {
        config.setFrom(rootProject.file("detekt.yml"))
        buildUponDefaultConfig = true
        source.setFrom(sources)
    }
    // Detekt takes one limit per rule, so code that is not a screen gets its lower size limits in a
    // second run.
    val detektLogic =
        tasks.register<Detekt>("detektLogic") {
            description = "Checks the size limits for code that is not a screen."
            group = "verification"
            config.setFrom(rootProject.file("detekt-logic.yml"))
            buildUponDefaultConfig = false
            setSource(files(sources))
            include("**/*.kt")
            reports {
                html.required.set(false)
                md.required.set(false)
                sarif.required.set(false)
                txt.required.set(false)
                xml.required.set(false)
            }
        }
    // Not dependsOn: a finding in one run would stop the other from reporting.
    tasks.named<Detekt>("detekt") { finalizedBy(detektLogic) }
}
