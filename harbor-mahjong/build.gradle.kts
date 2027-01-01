// Harbor-Mahjong: four-seat riichi mahjong drawn by a post-effect shader (lobby only).
// The shader, textures, font and sounds live only in the server's pack folder, not in this repository.
plugins {
    // Use the mapped server packet types for the viewer-only rhythm seat.
    id("harbor.paper-nms")
}

dependencies {
    testImplementation(libs.gson)
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.mariadb)
}
