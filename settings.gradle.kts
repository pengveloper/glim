pluginManagement {
    repositories {
        google {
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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "glim"
include(":kit")
include(":ask")
include(":pad")
include(":web")
include(":route")
include(":hud")
include(":relay")
include(":read")
include(":cue")
include(":talk")
include(":bus")
include(":caption")
include(":height")
include(":level")
include(":neck")
include(":stretch")
include(":doze")
include(":count")
include(":stride")
include(":tilt")
include(":nodok")
include(":tune")
include(":sound")
include(":filler")
include(":timer")
include(":memo")
include(":sun")
include(":hue")
include(":vocab")
include(":label")
include(":quote")
include(":rsvp")
include(":price")
include(":steps")
include(":glance")
include(":pin")
include(":sky")
include(":act")
include(":recall")
include(":plan")
include(":flip")
include(":stick")
include(":cook")
include(":whisper")
include(":room")
include(":ieum")
