// Harbor-Fishing: fishing, minigames, traps
plugins {
    id("harbor.paper-module")
}

dependencies {
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    compileOnly(project(":harbor-jobs"))
    testImplementation(project(":harbor-jobs"))
    // Optional dependency: clean up trap blocks on season transition (SeasonHook)
    compileOnly(project(":harbor-season"))
    // Optional dependency (proposed): tackle shop dialog action fishing:enchant (rod-only enchants)
    compileOnly(project(":harbor-npc"))
}

// JOML (Display transform matrices) uses an old class file format that triggers javac classfile warnings; silence only that warning
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-classfile")
}
