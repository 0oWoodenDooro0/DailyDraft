plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt) apply false
}

ktlint {
    version.set(libs.versions.ktlint.get())
    ignoreFailures.set(false)
    filter {
        exclude("**/generated/**")
    }
}
