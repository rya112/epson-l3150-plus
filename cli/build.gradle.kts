plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    applicationName = "verso"
    mainClass = "io.github.rya112.verso.cli.MainKt"
}

dependencies {
    implementation(project(":core"))
    implementation(libs.pdfbox)
}
