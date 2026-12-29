// Harbor-Social: friends, popularity, player profile, Sora Talk messenger (proposed)
plugins {
    // NMS: the Sora Talk screen resends its title under the same container id (cursor stays put)
    id("harbor.paper-nms")
}

dependencies {
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.mariadb)
    testRuntimeOnly(libs.flyway.mysql)
    compileOnly(project(":harbor-shop"))
    compileOnly(project(":harbor-quest"))
    // Optional: profile figures (job, collection percent, equipped title) where those modules run
    compileOnly(project(":harbor-jobs"))
    compileOnly(project(":harbor-collection"))
    compileOnly(project(":harbor-season"))
    compileOnly(project(":harbor-world"))
    compileOnly(project(":harbor-boss"))
    compileOnly(project(":harbor-fishing"))
    compileOnly(project(":harbor-economy"))
}
