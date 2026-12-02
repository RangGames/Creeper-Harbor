// Game module that also uses NMS (Mojang-mapped server classes) through paperweight-userdev, e.g.
// Harbor-Shop's client-side cosmetic entities. Paper runs Mojang-mapped plugins as they are, so
// the jar is not reobfuscated. Repositories come from settings.gradle.kts.
plugins {
    id("harbor.paper-module")
    id("io.papermc.paperweight.userdev")
}

val libs = the<VersionCatalogsExtension>().named("libs")

paperweight.injectPaperRepository = false
paperweight.reobfArtifactConfiguration =
    io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION

dependencies {
    paperweight.devBundle("org.purpurmc.purpur", libs.findVersion("purpur").get().requiredVersion)
}

// The jar is used Mojang-mapped as it is: hide paperweight's reobf variant so dist (which asks for
// the plain runtime jar) does not have two candidates
configurations.matching { it.name == "reobf" }.configureEach { isCanBeConsumed = false }
