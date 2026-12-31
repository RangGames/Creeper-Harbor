import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway

// Shared by all Harbor modules: Java 25, ErrorProne + NullAway, Spotless, JUnit 5, warnings = errors
plugins {
    `java-library`
    id("net.ltgt.errorprone")
    id("net.ltgt.nullaway")
    id("com.diffplug.spotless")
}

val libs = the<VersionCatalogsExtension>().named("libs")

fun lib(alias: String) = libs.findLibrary(alias).get()

group = "wiki.creeper.harbor"
version = "0.1.0-SNAPSHOT"

java {
    toolchain.languageVersion = JavaLanguageVersion.of(libs.findVersion("java").get().requiredVersion)
}

dependencies {
    errorprone(lib("errorprone-core"))
    errorprone(lib("nullaway"))
    compileOnlyApi(lib("jspecify"))
    testCompileOnly(lib("jspecify"))
    testImplementation(platform(lib("junit-bom")))
    testImplementation(lib("junit-jupiter"))
    testRuntimeOnly(lib("junit-launcher"))
}

nullaway {
    annotatedPackages.add("wiki.creeper.harbor")
}

tasks.withType<JavaCompile>().configureEach {
    val isTestCompile = name.contains("Test")
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(
        listOf("-Xlint:all,-processing,-serial,-this-escape", "-Werror", "-parameters"),
    )
    options.errorprone {
        disableWarningsInGeneratedCode = true
        // The English summary-sentence rule does not fit Korean Javadoc
        disable("MissingSummary")
        nullaway {
            // Test code is excluded from null checks (enforced on main code only)
            if (isTestCompile) disable() else error()
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

spotless {
    // The main dev environment is Windows, so Java sources are stored as CRLF. Normalize to the same line endings on other OSes too
    lineEndings = com.diffplug.spotless.LineEnding.WINDOWS
    java {
        target("src/*/java/**/*.java")
        googleJavaFormat().aosp()
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
}

// Direct command clicks can open a client permission prompt. Check every production
// module, including new ones, even when only a plugin jar is built.
val checkCommandClicks = tasks.register("checkCommandClicks") {
    val sources = sourceSets.main.get().allJava
    inputs.files(sources).withPropertyName("productionJava")
    doLast {
        val direct = Regex("""\brunCommand\s*\(|::\s*runCommand\b|\bRUN_COMMAND\b|(?i:<click:run_command:[^"])""")
        val violations = sources.files.filter { it.isFile }.mapNotNull { file ->
            val text = file.readText()
            val match = direct.findAll(text).firstOrNull {
                // Reading a template action to build a dialog is not a client click.
                !(it.value == "RUN_COMMAND" &&
                    text.substring(0, it.range.first).endsWith("event.action().equals(ClickEvent.Action."))
            } ?: return@mapNotNull null
            file.name + ":" + (1 + text.take(match.range.first).count { it == '\n' })
        }
        check(violations.isEmpty()) {
            "Use CommandClicks.run for trusted player buttons instead of client commands: " +
                violations.joinToString()
        }
    }
}
tasks.compileJava { dependsOn(checkCommandClicks) }
