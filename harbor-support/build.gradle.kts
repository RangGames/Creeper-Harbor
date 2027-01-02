plugins {
    id("harbor.paper-module")
}

dependencies {
    compileOnly(project(":harbor-quest"))
    testImplementation(project(":harbor-quest"))
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:-classfile")
}
