pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "YueJing"

include(":app")
include(":core:model")
include(":core:database")
include(":core:parser")
include(":core:remote")
include(":core:source")
include(":core:reader-engine")
include(":core:data")
include(":core:datastore")
include(":core:designsystem")
include(":feature:bookshelf")
include(":feature:reader")
include(":feature:library")
include(":feature:settings")
include(":source-checker")
