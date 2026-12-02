plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.errorprone.gradle)
    implementation(libs.nullaway.gradle)
    implementation(libs.spotless.gradle)
    implementation(libs.shadow.gradle)
    implementation(libs.run.paper.gradle)
    implementation(libs.run.velocity.gradle)
    // Harbor-Shop NMS packets (client-side cosmetic entities); on the same classpath as the other
    // convention plugins so sibling projects share their build services
    implementation(libs.paperweight.userdev.gradle)
}
