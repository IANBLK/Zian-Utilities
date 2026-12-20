plugins {
    java
    kotlin("jvm")
    id("net.neoforged.moddev")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
    maven("https://www.cursemaven.com")
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeGroup("maven.modrinth") }
    }
    maven("https://artefacts.cobblemon.com/releases/")
    maven("https://thedarkcolour.github.io/KotlinForForge/")
    maven("https://maven.neoforged.net/releases/")
    exclusiveContent {
        forRepository { maven("https://dl.cloudsmith.io/public/geckolib3/geckolib/maven/") }
        filter { includeGroup("software.bernie.geckolib") }
    }
}

neoForge {
    version = providers.gradleProperty("neo_version").get()

    runs {
        create("breedingSmoke") {
            server()
            gameDirectory = project.file("build/breeding-smoke")
            programArgument("--nogui")
        }
        create("server") {
            server()
            programArgument("--nogui")
        }
    }

    mods {
        create(providers.gradleProperty("mod_id").get()) {
            sourceSet(sourceSets.main.get())
            sourceSet(project(":core").extensions.getByType<SourceSetContainer>().getByName("main"))
        }
    }

    unitTest {
        enable()
        testedMod = mods.getByName(providers.gradleProperty("mod_id").get())
    }
}

// Not on the test runtime classpath: FML would load it as a mod and demand GeckoLib and Asymmetric Battles.
val raidDensJar by configurations.creating { isTransitive = false }
val geckoJar by configurations.creating { isTransitive = false }

dependencies {
    implementation(project(":core"))

    compileOnly("curse.maven:cobblemon-687131:${providers.gradleProperty("cobblemon_file_id").get()}") {
        isTransitive = false
    }

    compileOnly("thedarkcolour:kotlinforforge-neoforge:${providers.gradleProperty("kotlin_for_forge_version").get()}")

    // Cobblemon Raid Dens (neoforge, MIT): optional module, compile and test only, never bundled.
    compileOnly("maven.modrinth:cobblemonraiddens:${providers.gradleProperty("raiddens_version_id").get()}") { isTransitive = false }
    testCompileOnly("maven.modrinth:cobblemonraiddens:${providers.gradleProperty("raiddens_version_id").get()}") { isTransitive = false }
    // RaidCrystalBlockEntity implements GeoBlockEntity: javac needs it to read the crystal (never bundled; Raid Dens brings it).
    compileOnly("software.bernie.geckolib:geckolib-neoforge-1.21.1:4.9.6") { isTransitive = false }
    // Jade 15.10.6 (optional): the crystal tooltip. Compile only, never bundled; the plugin class is only read by Jade itself.
    compileOnly("maven.modrinth:jade:${providers.gradleProperty("jade_version_id").get()}") { isTransitive = false }
    add("geckoJar", "software.bernie.geckolib:geckolib-neoforge-1.21.1:4.9.6") { isTransitive = false }
    add("raidDensJar", "maven.modrinth:cobblemonraiddens:${providers.gradleProperty("raiddens_version_id").get()}") { isTransitive = false }

    runtimeOnly("curse.maven:cobblemon-687131:${providers.gradleProperty("cobblemon_file_id").get()}") { isTransitive = false }
    runtimeOnly("curse.maven:zian-core-1883399:10400519")
    runtimeOnly("thedarkcolour:kotlinforforge-neoforge:${providers.gradleProperty("kotlin_for_forge_version").get()}")


    testCompileOnly("curse.maven:cobblemon-687131:${providers.gradleProperty("cobblemon_file_id").get()}") {
        isTransitive = false
    }
    testRuntimeOnly("curse.maven:cobblemon-687131:${providers.gradleProperty("cobblemon_file_id").get()}") {
        isTransitive = false
    }
    testRuntimeOnly("curse.maven:zian-core-1883399:10400519")
    testRuntimeOnly("thedarkcolour:kotlinforforge-neoforge:${providers.gradleProperty("kotlin_for_forge_version").get()}")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val generateModMetadata by tasks.registering(ProcessResources::class) {
    val replaceProperties = mapOf(
        "minecraft_version" to providers.gradleProperty("minecraft_version").get(),
        "minecraft_version_range" to providers.gradleProperty("minecraft_version_range").get(),
        "neo_version" to providers.gradleProperty("neo_version").get(),
        "loader_version_range" to providers.gradleProperty("loader_version_range").get(),
        "mod_id" to providers.gradleProperty("mod_id").get(),
        "mod_name" to providers.gradleProperty("mod_name").get(),
        "mod_license" to providers.gradleProperty("mod_license").get(),
        "mod_version" to providers.gradleProperty("mod_version").get()
    )

    inputs.properties(replaceProperties)
    expand(replaceProperties)
    from("src/main/templates")
    into(layout.buildDirectory.dir("generated/sources/modMetadata"))
}

sourceSets.main {
    resources.srcDir(generateModMetadata)
}

neoForge.ideSyncTask(generateModMetadata)

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.jar {
    from(rootProject.file("LICENSE")) { into("META-INF") }
    from(rootProject.file("THIRD_PARTY_LICENSES.md")) { into("META-INF") }
    exclude("com/zianblk/zianutilities/neoforge/breeding/BreedingSmoke*.class")
    if (!project.hasProperty("keepBreedingEditorSmoke")) exclude("com/zianblk/zianutilities/neoforge/breeding/BreedingEditorSmoke*.class")
    if (!project.hasProperty("keepRaidSmoke")) exclude("com/zianblk/zianutilities/neoforge/raids/RaidSmoke*.class")
    if (!project.hasProperty("keepPaseSmoke")) exclude("com/zianblk/zianutilities/neoforge/pase/PaseSmoke*.class", "com/zianblk/zianutilities/neoforge/pase/CalendarSmoke*.class")
    if (!project.hasProperty("keepSlotSmoke")) exclude("com/zianblk/zianutilities/neoforge/pase/SlotSmoke*.class")
    archiveFileName.set("Zian-Utilities-${providers.gradleProperty("mod_version").get()}-NeoForge-1.21.1.jar")

    // Core stays a separate Gradle module for architecture/testing, while the
    // published NeoForge mod remains a single deployable JAR.
    dependsOn(project(":core").tasks.named("jar"))
    from({
        project(":core").tasks.named<Jar>("jar").get().archiveFile.get().asFile.let { zipTree(it) }
    })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.test {
    useJUnitPlatform()
    systemProperty("zian.raiddens.jar", raidDensJar.incoming.artifacts.artifactFiles.asPath)
    systemProperty("zian.geckolib.jar", geckoJar.incoming.artifacts.artifactFiles.asPath)
    if (System.getProperty("os.name").lowercase().contains("windows")) systemProperty("junit.jupiter.tempdir.cleanup.mode.default", "NEVER")
}

kotlin { jvmToolchain(21); compilerOptions { apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2); languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2) } } // API 2.2: runs on Kotlin for Forge 5.10+
