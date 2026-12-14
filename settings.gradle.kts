pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "kubi"

include(
    "kubi-language",
    "kubi-framework",
    "kubi-codegen-kotlin",
    "kubi-project",
    "kubi-tooling",
    "kubi-blocks-greetings",
    "kubi-runtime-canvas",
    "kubi-blocks-canvas",
    "kubi-ide",
)
