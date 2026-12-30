// Harbor-Shop: pearls (paid currency), cosmetics, season pass, donor tiers, Tebex payment intake (docs 20 ch. 12)
plugins {
    // NMS packets for client-side cosmetic entities (backpacks ride the player only on clients,
    // like HMCCosmetics)
    id("harbor.paper-nms")
}

dependencies {
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.mariadb)
    testRuntimeOnly(project(":harbor-economy"))

    // Required: catch presentation (Fishing api), commemorative skin conditions and collection cosmetics (Collection api), season clock, transition hooks and titles (Season api)
    compileOnly(project(":harbor-fishing"))
    compileOnly(project(":harbor-jobs"))
    compileOnly(project(":harbor-collection"))
    compileOnly(project(":harbor-season"))
    // Optional: World api (registers equipped ship skins via ShipSkinProvider)
    compileOnly(project(":harbor-world"))
    // Optional: posed emotes (taunt) play on a Model Engine model in the player's skin when Model Engine is installed (a vanilla stand-in otherwise)
    compileOnly("com.ticxo.modelengine:ModelEngine:R4.1.1")
    testImplementation(project(":harbor-fishing"))
    testImplementation(project(":harbor-jobs"))
    testImplementation(project(":harbor-collection"))
    testImplementation(project(":harbor-season"))
}

// JOML (Display transform matrices) uses an old class file format that triggers javac classfile warnings; silence only that warning
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-classfile")
}
