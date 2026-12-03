pluginManagement {
    repositories {
        mavenLocal {
            content {
                includeGroup("com.android.tools.lint")
                includeGroup("com.android.tools.external.com-intellij")
                includeGroup("com.android.tools.external.org-jetbrains")
                includeGroup("com.android.tools")
            }
        }
        maven("https://maven.aliyun.com/repository/google") {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://dl.google.com/dl/android/maven2") {
            content {
                includeGroupByRegex("androidx\\.core.*")
            }
        }
        mavenLocal {
            content {
                includeGroup("com.android.tools.lint")
                includeGroup("com.android.tools.external.com-intellij")
                includeGroup("com.android.tools.external.org-jetbrains")
                includeGroup("com.android.tools")
            }
        }
        maven("https://maven.aliyun.com/repository/google") {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "NotificationHistoryViewer"
include(":app")
