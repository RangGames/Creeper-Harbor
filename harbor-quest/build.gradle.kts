// Harbor-Quest: quests, request board, harbor chronicle, server progress
plugins {
    id("harbor.paper-module")
}

dependencies {
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.mariadb)

    compileOnly(project(":harbor-economy"))
    // Required dependencies (docs 20 6.2, 0.3): only each module's api package is used
    compileOnly(project(":harbor-npc"))
    testImplementation(project(":harbor-npc"))
    compileOnly(project(":harbor-fishing"))
    testImplementation(project(":harbor-fishing"))
    compileOnly(project(":harbor-collection"))
    compileOnly(project(":harbor-jobs"))
    compileOnly(project(":harbor-season"))
    // Optional: query live encounter membership only when Boss is enabled.
    compileOnly(project(":harbor-boss"))
    // Optional: World api (registers the highest unlocked region using World's check).
    compileOnly(project(":harbor-world"))
}

// The Fishing api pulls in JOML (Display transform matrices), which triggers javac classfile warnings; silence only that warning
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-classfile")
}

// The shared progress table also contains quests installed only on the other backend.
// Ship their IDs without registering their NPCs, objectives or rewards locally.
val regionalIndex = layout.buildDirectory.dir("generated/regionalIndex")
val regionalQuests = tasks.register("regionalQuests") {
    val roots = listOf("play", "lobby").associateWith {
        rootProject.fileTree("$it-content/quests") { include("**/*.yml") }
    }
    inputs.files(roots.values)
    outputs.dir(regionalIndex)
    doLast {
        roots.forEach { (role, files) ->
            val ids = files.flatMap { file ->
                file.readLines().filter { it.startsWith("- id: quest/region/") }
                    .map { it.substringAfter("- id: ").substringBefore("#").trim() }
            }
            val output = regionalIndex.get().file("region-$role.txt").asFile
            output.parentFile.mkdirs()
            // The original quick menu quest lives only in the deployed lobby's reo.yml.
            val legacy = if (role == "lobby") listOf("quest/region/reo_quick_menu") else emptyList()
            output.writeText((ids + legacy).toSortedSet().joinToString("\n"))
        }
    }
}
tasks.processResources { from(regionalQuests) }
