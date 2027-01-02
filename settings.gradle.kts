rootProject.name = "creeper-harbor"

pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // PREFER_SETTINGS (not FAIL_ON_PROJECT_REPOS): paperweight-userdev (Harbor-Shop NMS) always
    // adds its own repositories; they are ignored and everything resolves from the list below
    repositoriesMode = RepositoriesMode.PREFER_SETTINGS
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.purpurmc.org/snapshots")
        // Minecraft server libraries (paperweight-userdev dev bundle setup)
        maven("https://libraries.minecraft.net/")
        // Skript API (Harbor-Skript compile only)
        maven("https://repo.skriptlang.org/releases") {
            content { includeGroup("com.github.SkriptLang") }
        }
        // PlaceholderAPI (Harbor-Core compile only: the %harbor_head%… expansion)
        maven("https://repo.extendedclip.com/releases/") {
            content { includeGroup("me.clip") }
        }
        // Model Engine API (Harbor-Jobs compile only: the job selection screen's posed character)
        maven("https://mvn.lumine.io/repository/maven-public/") {
            content { includeGroup("com.ticxo.modelengine") }
        }
    }
}

include(
    "harbor-common",
    "harbor-core",
    "harbor-proxy",
    "harbor-limbo",
    "harbor-jobs",
    "harbor-fishing",
    "harbor-collection",
    "harbor-npc",
    "harbor-quest",
    "harbor-economy",
    "harbor-world",
    "harbor-boss",
    "harbor-season",
    "harbor-shop",
    "harbor-wildlife",
    "harbor-skript",
    "harbor-web",
    "harbor-support",
    "harbor-mahjong",
    "harbor-social",
    "harbor-tools",
)
