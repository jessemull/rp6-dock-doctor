import com.android.build.api.dsl.Lint
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/** Pure Kotlin modules, still checked by Android Lint. */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.jvm")
            pluginManager.apply("com.android.lint")
            extensions.configure<Lint> {
                configureShared(this@with, checkDependencies = false)
            }
            configureKotlin()
            configureKotlinQuality()
        }
}
