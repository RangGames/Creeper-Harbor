// Harbor-Tools: content validation CLI (run in CI). Uses the same loader code as the server plugins.
plugins {
    id("harbor.java")
    application
}

dependencies {
    implementation(project(":harbor-common"))
    // Module content types (only classes that do not use the server API are loaded)
    implementation(project(":harbor-core"))
    implementation(project(":harbor-jobs"))
    implementation(project(":harbor-fishing"))
    implementation(project(":harbor-collection"))
    implementation(project(":harbor-economy"))
    implementation(project(":harbor-season"))
    implementation(project(":harbor-npc"))
    implementation(project(":harbor-quest"))
    implementation(project(":harbor-shop"))
    implementation(project(":harbor-boss"))
    implementation(project(":harbor-world"))
    implementation(project(":harbor-wildlife"))
    implementation(project(":harbor-social"))
    implementation(libs.snakeyaml)
    implementation(libs.gson)
}

application {
    mainClass = "wiki.creeper.harbor.tools.HarborTools"
}

// ./gradlew validateContent → validates the content/ folder. Fails on errors
val validateContent = tasks.register<JavaExec>("validateContent") {
    group = "verification"
    description = "content/ YAML을 서버와 같은 로더로 검사한다"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    args("validate", rootProject.layout.projectDirectory.dir("content").asFile.absolutePath)
}

// ./gradlew packIndex -Ppack=<resource pack folder or zip> → content/resource_pack.yml (item_model and sound lists in the pack)
val packIndex = tasks.register<JavaExec>("packIndex") {
    group = "content"
    description = "리소스팩에서 content/resource_pack.yml을 만든다 (-Ppack=<폴더 또는 zip>)"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    val pack = providers.gradleProperty("pack")
    val contentDir = rootProject.layout.projectDirectory.dir("content").asFile.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("pack-index", pack.orNull ?: throw GradleException("-Ppack=<리소스팩 폴더 또는 zip>이 필요합니다"), contentDir)
    })
}

// ./gradlew behaviourImport -Pproto=<build_pack.py> [-PprotoMode=replace] [-PimpulseScale=<x>] → content/wildlife/behaviours.yml
// (wildlife prototype GROUPS·BEHAVE tables; merge keeps the file's values and adds what is missing)
val behaviourImport = tasks.register<JavaExec>("behaviourImport") {
    group = "content"
    description = "데이터팩 시제품 build_pack.py의 GROUPS·BEHAVE 표를 content/wildlife/behaviours.yml로 옮긴다 (-Pproto=<파일>)"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    val proto = providers.gradleProperty("proto")
    val mode = providers.gradleProperty("protoMode")
    val scale = providers.gradleProperty("impulseScale")
    val contentDir = rootProject.layout.projectDirectory.dir("content").asFile.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("behaviour-import", proto.orNull ?: throw GradleException("-Pproto=<build_pack.py>가 필요합니다"), contentDir,
            mode.getOrElse("merge")) + listOfNotNull(scale.orNull)
    })
}

// ./gradlew rigImport -Prigs=<resource pack assets/harbor/rigs/fish or rigs/boss folder> [-PrigStep=<ticks>] → content/rigs/{fish,boss}/<name>.yml (rig conversion)
val rigImport = tasks.register<JavaExec>("rigImport") {
    group = "content"
    description = "리소스팩 리그 JSON(harbor_rig_v1)을 content/rigs/fish·boss/*.yml로 바꾼다 (-Prigs=<폴더>)"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    val rigs = providers.gradleProperty("rigs")
    val step = providers.gradleProperty("rigStep")
    val contentDir = rootProject.layout.projectDirectory.dir("content").asFile.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("rig-import", rigs.orNull ?: throw GradleException("-Prigs=<리그 JSON 폴더>가 필요합니다"), contentDir) +
            listOfNotNull(step.orNull)
    })
}

// ./gradlew hudAtlas → regenerates the shader HUD glyph atlas (harbor-pack textures/effect/fx_hud.png, HudAtlas)
val hudAtlas = tasks.register<JavaExec>("hudAtlas") {
    group = "content"
    description = "셰이더 HUD 글자 아틀라스(fx_hud.png)를 다시 만든다"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    val png = rootProject.layout.projectDirectory
        .file("harbor-common/src/main/resources/harbor-pack/assets/harbor/textures/effect/fx_hud.png").asFile.absolutePath
    args("hud-atlas", png)
}

// ./gradlew chartImages [-PchartSurveys=<server plugins/Harbor-World/charts>] → models-src/chart/<region>.png (sea chart pictures, World ChartArt)
// and the sea_chart / treasure_map item icons in models-src/pack (ChartGen)
val chartImages = tasks.register<JavaExec>("chartImages") {
    group = "content"
    description = "지역 해도 그림(models-src/chart)과 해도·보물 지도 아이템 아이콘을 다시 만든다"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    val surveys = providers.gradleProperty("chartSurveys")
    val contentDir = rootProject.layout.projectDirectory.dir("content").asFile.absolutePath
    val modelsSrc = rootProject.layout.projectDirectory.dir("models-src").asFile.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("chart-images", contentDir, modelsSrc) + listOfNotNull(surveys.orNull)
    })
}

// ./gradlew dungeonStructures → regenerates the dungeon room structures (content/structures/dungeon/**/*.nbt, DungeonStructures)
// and the field boss arenas (content/structures/boss/*.nbt, BossArenas)
val dungeonStructures = tasks.register<JavaExec>("dungeonStructures") {
    group = "content"
    description = "해저 유적 던전 방 구조물(.nbt)을 content/structures/dungeon/에 다시 만든다"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    args("dungeon-structures", rootProject.layout.projectDirectory.dir("content").asFile.absolutePath)
}
