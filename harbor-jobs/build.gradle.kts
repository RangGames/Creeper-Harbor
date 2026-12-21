// Harbor-Jobs: jobs, advancement, skill trees
plugins {
    // NMS: the job selection screen sends the client an empty container while it is open
    id("harbor.paper-nms")
}

dependencies {
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.mariadb)
    testRuntimeOnly(libs.flyway.mysql)
    // Optional dependency (docs 20 0.3): NPC dialog actions job:change_line and job:reset_skill, advancement cutscene (CutsceneService)
    compileOnly(project(":harbor-npc"))
    // Optional: the job selection screen shows a Model Engine model in the player's skin when Model Engine is installed (a plain mannequin otherwise)
    compileOnly("com.ticxo.modelengine:ModelEngine:R4.1.1")
}

// JOML (Display transform of the selection screen's panels) uses an old class file format that triggers javac classfile warnings; silence only that warning
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-classfile")
}
