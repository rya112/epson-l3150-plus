plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    applicationName = "l3150plus"
    mainClass = "io.github.rya112.l3150plus.cli.MainKt"
}

dependencies {
    implementation(project(":core"))
    implementation(libs.pdfbox)
}
