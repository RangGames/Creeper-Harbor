// Harbor-Season: season transitions, season pass
plugins {
    id("harbor.paper-module")
}

dependencies {
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.mariadb)
}
