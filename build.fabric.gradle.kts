plugins {
    // Applies the Loom variant matching this node's Minecraft version.
    id("dev.kikugie.loom-back-compat")
}

fun prop(key: String): String = sc.properties.get<String>(key)

val modId = property("mod_id").toString()
val modName = property("mod_name").toString()
val modAuthor = property("mod_author").toString()
// Read here: inside a task, property() looks at the task, and a task has its own description.
val modDescription = property("description").toString()
val requiredJava: JavaVersion = JavaVersion.toVersion(prop("mod.java"))
val mcBuild: String = prop("mod.mc_build")

version = property("mod_version").toString()
base.archivesName = "${property("archives_base_name")}-fabric-$mcBuild"

// Whether a mod JES links up with has a build for this version and loader.
fun has(mod: String) = !sc.properties.getOrNull<String>("deps.$mod").isNullOrEmpty()
val withoutIntegrations = integrationsToLeaveOut(::has)
// FTB Quests in the runs, unless -Pftbquests=false.
val ftbQuestsInRuns = has("ftbquests") && findProperty("ftbquests")?.toString() != "false"

sourceSets.main {
    // Loader code sits in fabric/forge/neoforge packages; each loader compiles only its own.
    java.exclude("**/forge/**", "**/neoforge/**")
    java.exclude(withoutIntegrations)
    resources.srcDir(rootProject.file("src/fabric/resources"))
    // Data whose format changes between Minecraft versions, one folder per format (mod.resources).
    resources.srcDir(rootProject.file("src/versioned/${prop("mod.resources")}/resources"))
}

// Game tests build as a second mod that never ships. It sees the main classes through main's output.
val gametest: SourceSet = sourceSets.create("gametest") {
    java.exclude("**/forge/**", "**/neoforge/**")
    java.exclude(withoutIntegrations)
    // From 26.3 the game refuses a loot table that nests itself, and won't start, so the test of one stays out.
    if (sc.current.parsed >= "26.3") resources.exclude("data/justenoughstructures_gametest/loot_table/chests/nests_itself.json")
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().runtimeClasspath + sourceSets.main.get().output
}

// With -Plootintegrations the run has the real Loot Integrations, so the tests' stand-ins for its classes
// and its tag only compile the tests, in a set of their own, and never load beside it.
if (hasProperty("lootintegrations")) {
    val lootIntegrationsStandIns = sourceSets.create("lootIntegrationsStandIns") {
        java.setSrcDirs(listOf<Any>())
        java.srcDir(provider { gametest.java.srcDirs })
        java.include("com/lootintegrations/**")
        compileClasspath += sourceSets.main.get().compileClasspath
    }
    gametest.java.exclude("com/lootintegrations/**")
    gametest.resources.exclude("data/lootintegrations/tags/**")
    gametest.compileClasspath += lootIntegrationsStandIns.output
}

repositories {
    maven("https://maven.terraformersmc.com/releases") { name = "TerraformersMC" }
    maven("https://maven.shedaniel.me/") { name = "Shedaniel" }
    maven("https://maven.blamejared.com/") {
        name = "BlameJared"
        content { includeGroup("mezz.jei") }
    }
    maven("https://api.modrinth.com/maven") {
        name = "Modrinth"
        content { includeGroup("maven.modrinth") }
    }
    // FTB Quests and the FTB libraries it needs, which are only on FTB's own maven.
    maven("https://maven.ftb.dev/releases") {
        name = "FTB"
        content { includeGroup("dev.ftb.mods") }
    }
}

// Popular structure mods, for trying the browser against a modpack's worth of structures; the recipe
// viewer comes from -Pviewer. They're only on the dev runtime classpath, so they never end up in the
// built jar. Off on CI, and -Pdev_mods=false turns them off locally. Pinned to Modrinth version ids,
// per Minecraft version.
val devMods = mapOf(
    "1.20.1" to listOf(
        // Moog's
        "mes-moogs-end-structures:ROvChtQg", "moogs-voyager-structures:dMwX4GPR", "mns-moogs-nether-structures:bcwhyj8t",
        "mss-moogs-soaring-structures:Fu2E23KF", "mmv-moogs-missing-villages:uwxEdo7J", "mtr-moogs-temples-reimagined:Gcx1X3Ji",
        "mmr-moogs-mineshafts-reimagined:fjkyFY5g", "mos-moogs-ocean-structures:O1LxGHhC",
        // YUNG's
        "yungs-better-dungeons:nidyvq2m", "yungs-better-mineshafts:qLnQnqXS", "yungs-better-strongholds:yV6hn0bB",
        "yungs-better-ocean-monuments:4c00pjbt", "yungs-better-desert-temples:1Z9HNWpj", "yungs-better-jungle-temples:6LPrzuB0",
        "yungs-better-witch-huts:lYpHN3iF", "yungs-better-nether-fortresses:FL88RLRu", "yungs-better-end-island:qJTsmyiE",
        "yungs-bridges:hvfjXu8d", "yungs-extras:pfVTUz1L",
        // Other big structure mods
        "repurposed-structures-fabric:jaRcykAY", "towns-and-towers:7ZwnSrVW", "structory:FkaSuQb0", "structory-towers:fTl6NfPL",
        "when-dungeons-arise:Vd5XOXlj", "dungeons-and-taverns:d1sY0JqV", "explorify:CuBdAr31",
        // Structure compass. The recipe viewer is picked with -Pviewer, below.
        "explorers-compass:qD2j03H6",
        // Libraries the above need
        "moogs-structure-lib:ynssyzOT", "yungs-api:lscV1N5k", "cristel-lib:tBnivdbu", "cloth-config:2xQdCMyG",
        "resourceful-config:2gStMKhM", "midnightlib:rXX4FCV8",
    ),
    "1.21.1" to listOf(
        // Moog's
        "mes-moogs-end-structures:S7bUhX4n", "moogs-voyager-structures:PiFoSPXI", "mns-moogs-nether-structures:OLTqXnsN",
        "mss-moogs-soaring-structures:O20bIWkj", "mmv-moogs-missing-villages:fjpmujqZ", "mtr-moogs-temples-reimagined:RvfqP9Zb",
        "mmr-moogs-mineshafts-reimagined:JJc7pNHb", "mos-moogs-ocean-structures:QfMITqh9",
        // YUNG's
        "yungs-better-dungeons:fQ7EjDPE", "yungs-better-mineshafts:4ybDuGhA", "yungs-better-strongholds:uYZShp1p",
        "yungs-better-ocean-monuments:TGK6gpeO", "yungs-better-desert-temples:M6eeDRkC", "yungs-better-jungle-temples:uiGCmR8O",
        "yungs-better-witch-huts:bdpPtvTn", "yungs-better-nether-fortresses:gxBGYcIL", "yungs-better-end-island:zpUYcjIg",
        "yungs-bridges:8h9N9fvs", "yungs-extras:aVsikHca",
        // Other big structure mods
        "repurposed-structures-fabric:JRMMCb1O", "towns-and-towers:DZxwgj6V", "structory:TUbwu7eG", "structory-towers:ziO4YIv1",
        "when-dungeons-arise:g8oglmT0", "dungeons-and-taverns:EUlNXs9V", "explorify:CuBdAr31",
        // Structure compass
        "explorers-compass:qSRKiE4D",
        // Libraries the above need
        "moogs-structure-lib:wwRK5XgA", "yungs-api:9rzwORd6", "cristel-lib:K1dyr5gj", "cloth-config:HpMb5wGb",
        "resourceful-config:dQh99ERC", "midnightlib:as2ZKoB1",
    ),
    "26.1.2" to listOf(
        // Moog's
        "mes-moogs-end-structures:S7bUhX4n", "moogs-voyager-structures:PiFoSPXI", "mns-moogs-nether-structures:OLTqXnsN",
        "mss-moogs-soaring-structures:O20bIWkj", "mmv-moogs-missing-villages:fjpmujqZ", "mtr-moogs-temples-reimagined:RvfqP9Zb",
        "mmr-moogs-mineshafts-reimagined:JJc7pNHb", "mos-moogs-ocean-structures:QfMITqh9",
        // YUNG's
        "yungs-better-dungeons:ZAy29qXU", "yungs-better-mineshafts:PCdPUNQs", "yungs-better-strongholds:aYR5vkpj",
        "yungs-better-ocean-monuments:8ZhDJBgB", "yungs-better-desert-temples:8MkDZkJA", "yungs-better-jungle-temples:h8i7nZ2w",
        "yungs-better-witch-huts:HEnkLCGz", "yungs-better-nether-fortresses:itXNeE2A", "yungs-better-end-island:382LcHvk",
        "yungs-bridges:Emt3LgQS", "yungs-extras:LxlVkvKv",
        // Other big structure mods. Repurposed Structures and When Dungeons Arise have no 26.1 build.
        "towns-and-towers:eN3WLQ3P", "structory:TUbwu7eG", "structory-towers:ziO4YIv1", "dungeons-and-taverns:Su1qplQ7",
        "explorify:CuBdAr31",
        // Structure compass
        "explorers-compass:FN4lCamU",
        // Libraries the above need
        "moogs-structure-lib:SbVBqJiu", "yungs-api:lmLenYfY", "cristel-lib:JDTs3eQM", "cloth-config:GFM8zh9J",
        "resourceful-config:GMW14IUd", "midnightlib:jcj4Ev6D",
    ),
    // YUNG's has no build for 26.2.
    "26.2" to listOf(
        // Moog's
        "mes-moogs-end-structures:S7bUhX4n", "moogs-voyager-structures:PiFoSPXI", "mns-moogs-nether-structures:OLTqXnsN",
        "mss-moogs-soaring-structures:O20bIWkj", "mmv-moogs-missing-villages:fjpmujqZ", "mtr-moogs-temples-reimagined:RvfqP9Zb",
        "mmr-moogs-mineshafts-reimagined:JJc7pNHb", "mos-moogs-ocean-structures:QfMITqh9",
        // Other big structure mods
        "towns-and-towers:eN3WLQ3P", "structory:TUbwu7eG", "structory-towers:ziO4YIv1", "dungeons-and-taverns:y9AUViOD",
        "explorify:CuBdAr31",
        // Structure compass
        "explorers-compass:z6auypou",
        // Libraries the above need
        "moogs-structure-lib:KOfVwVft", "cristel-lib:6cKPC8Up", "cloth-config:Nv3xnWXd",
        "resourceful-config:RqoPv70U", "midnightlib:3uBvRFE9",
    ),
    "26.3" to listOf(
        // Moog's
        "mes-moogs-end-structures:S7bUhX4n", "moogs-voyager-structures:PiFoSPXI", "mns-moogs-nether-structures:OLTqXnsN",
        "mss-moogs-soaring-structures:O20bIWkj", "mmv-moogs-missing-villages:fjpmujqZ", "mtr-moogs-temples-reimagined:RvfqP9Zb",
        "mmr-moogs-mineshafts-reimagined:JJc7pNHb", "mos-moogs-ocean-structures:QfMITqh9",
        // Other big structure mods. YUNG's and Explorify have no 26.3 build.
        "towns-and-towers:yajFnGZS", "structory:GjOkOVW4", "structory-towers:5ntmnN83", "dungeons-and-taverns:WilF7nqU",
        // Structure compass
        "explorers-compass:69AbLioc",
        // Libraries the above need
        "moogs-structure-lib:SkD4H9XM", "cristel-lib:rWxmPrGC", "cloth-config:fg2uyxOW",
        "resourceful-config:IFB0XCI9", "midnightlib:wJeXgIoa",
    ),
)
val useDevMods = System.getenv("CI") == null && findProperty("dev_mods")?.toString() != "false"
// Performance mods that change chunk lookups, to check previews still work with them:
// -Pperformance_mods. A Modrinth version id: Lithium 0.15.4. C2ME ships nested jars, which only load
// from a mods folder, so game tests get it with -Pc2me instead.
val performanceMods = mapOf(
    "1.21.1" to listOf("lithium:N08Z8wog"),
)
// The real C2ME in the game test run, with -Pc2me (GameTestMods.kt).
val gameTestMods = GameTestMods(project)
// LuckPerms, for trying the Pack tools permission on a development server: -Pluckperms. Modrinth
// version ids: LuckPerms 5.4.140, and the Fabric Permissions API 0.3.1 it keeps inside its jar.
val luckPerms = mapOf(
    "1.21.1" to listOf("luckperms:l47d4ZWk", "fabric-permissions-api:62DUD085"),
)
// Which recipe viewer the dev runtime has, as they don't all get along: -Pviewer=jei (the default), emi or rei.
val viewer = findProperty("viewer")?.toString() ?: "jei"
// EMI Loot in the screenshot run, with -Pemi_loot and -Pviewer=emi (AutoshotMods.kt). Its jars go in
// their own folder, never on the classpath of a built jar.
val autoshotMods = AutoshotMods(project, useDevMods, viewer)
val autoshotModsDir: File = layout.buildDirectory.dir("autoshot-mods").get().asFile

dependencies {
    minecraft("com.mojang:minecraft:$mcBuild")
    // No-op on the unobfuscated versions; applies Mojang mappings on the obfuscated ones.
    loomx.applyMojangMappings()

    modImplementation("net.fabricmc:fabric-loader:${prop("deps.fabric_loader")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${prop("deps.fabric_api")}")
    // The JEI plugin only loads when JEI is installed, so its API is only needed to compile.
    if (has("jei")) modCompileOnly("mezz.jei:jei-$mcBuild-common-api:${prop("deps.jei")}")
    // The settings screen: Mod Menu opens it and Cloth Config draws it. Both optional.
    if (has("modmenu")) modCompileOnly("com.terraformersmc:modmenu:${prop("deps.modmenu")}")
    if (has("cloth_config")) modCompileOnly("me.shedaniel.cloth:cloth-config-fabric:${prop("deps.cloth_config")}") {
        exclude(group = "net.fabricmc.fabric-api")
    }
    // Likewise Explorer's Compass, which has no API: the link calls its own search.
    if (has("explorers_compass")) modCompileOnly("maven.modrinth:explorers-compass:${prop("deps.explorers_compass")}")
    // And the EMI and REI pages.
    if (has("emi")) modCompileOnly("maven.modrinth:emi:${prop("deps.emi")}")
    if (has("rei")) {
        modCompileOnly("maven.modrinth:rei:${prop("deps.rei")}")
        modCompileOnly("maven.modrinth:architectury-api:${prop("deps.architectury")}")
    }
    // And FTB Quests, whose Find Structure tasks open the browser, with the FTB Library its quest screen
    // is made of. Their own jars only: their POMs bring in recipe viewers.
    if (has("ftbquests")) {
        modCompileOnly("dev.ftb.mods:ftb-quests-fabric:${prop("deps.ftbquests")}") { isTransitive = false }
        modCompileOnly("dev.ftb.mods:ftb-library-fabric:${prop("deps.ftblibrary")}") { isTransitive = false }
        if (has("ftb_json5")) compileOnly("de.marhali:json5-java:${prop("deps.ftb_json5")}")
    }
    // In every run, dev mods or not, so the game tests of the link run against the real mod, on CI too;
    // -Pftbquests=false leaves it out. FTB Quests needs FTB Teams, Architectury up to 1.21, and the Team
    // Reborn Energy it carries inside its jar.
    if (ftbQuestsInRuns) {
        modLocalRuntime("dev.ftb.mods:ftb-quests-fabric:${prop("deps.ftbquests")}") { isTransitive = false }
        modLocalRuntime("dev.ftb.mods:ftb-library-fabric:${prop("deps.ftblibrary")}") { isTransitive = false }
        modLocalRuntime("dev.ftb.mods:ftb-teams-fabric:${prop("deps.ftbteams")}") { isTransitive = false }
        if (mcBuild.startsWith("1.")) modLocalRuntime("maven.modrinth:architectury-api:${prop("deps.architectury")}")
        modLocalRuntime("teamreborn:energy:${prop("deps.ftb_energy")}") { isTransitive = false }
        // FTB Library keeps it inside its jar, which Loom drops when it remaps the mod, up to 1.21.11.
        if (has("ftb_json5") && mcBuild.startsWith("1.")) localRuntime("de.marhali:json5-java:${prop("deps.ftb_json5")}")
    }

    if (useDevMods) {
        devMods[mcBuild].orEmpty().forEach { modLocalRuntime("maven.modrinth:$it") }
        when {
            viewer == "emi" && has("emi") -> modLocalRuntime("maven.modrinth:emi:${prop("deps.emi")}")
            viewer == "rei" && has("rei") -> {
                modLocalRuntime("maven.modrinth:rei:${prop("deps.rei")}")
                modLocalRuntime("maven.modrinth:architectury-api:${prop("deps.architectury")}")
            }
            has("jei") -> {
                modLocalRuntime("maven.modrinth:jei:${prop("deps.jei_runtime")}")
                prop("deps.jei_config").takeIf { it.isNotEmpty() }?.let { modLocalRuntime("maven.modrinth:mezzconfig:$it") }
            }
        }
        if (has("modmenu")) modLocalRuntime("com.terraformersmc:modmenu:${prop("deps.modmenu")}")
        if (hasProperty("performance_mods")) performanceMods[mcBuild].orEmpty().forEach { modLocalRuntime("maven.modrinth:$it") }
        // Libraries these mods bundle inside their jars, which Loom doesn't unpack in a dev environment:
        // YUNG's (Reflections), Cristel Lib (Jankson) and Cloth Config (basic-math).
        localRuntime("org.reflections:reflections:0.10.2")
        localRuntime("org.javassist:javassist:3.29.2-GA")
        localRuntime("blue.endless:jankson:1.2.3")
        localRuntime("me.shedaniel.cloth:basic-math:0.6.1")
    }
    if (hasProperty("luckperms")) luckPerms[mcBuild].orEmpty().forEach { modLocalRuntime("maven.modrinth:$it") }
}

loom {
    runs {
        // Per-node game directory, so worlds are never opened by a different Minecraft version.
        named("client") {
            client()
            configName = "Fabric Client"
            ideConfigGenerated(true)
            runDir("../../run/${project.name}")
        }
        named("server") {
            server()
            configName = "Fabric Server"
            ideConfigGenerated(true)
            runDir("../../run/${project.name}")
        }
        // Boots a headless server, runs every game test, writes a JUnit report and exits non-zero
        // if anything failed.
        register("gameTest") {
            server()
            configName = "Fabric Game Test"
            ideConfigGenerated(true)
            source(gametest)
            runDir("build/gametest")
            vmArg("-Dfabric-api.gametest")
            vmArg("-Dfabric-api.gametest.report-file=${layout.buildDirectory.get().asFile}/gametest/report.xml")
            // -Pperf also captures every installed structure and times it, into build/gametest/perf.csv.
            vmArg("-Djes.perf=${hasProperty("perf")}")
            // -Pedit_all loads every installed structure into an edit plot, not only the few the check needs.
            vmArg("-Djes.edit.all=${hasProperty("edit_all")}")
            // -Pperf=index_first builds the loot index first, as in a world just opened.
            vmArg("-Djes.perf.order=${findProperty("perf") ?: ""}")
            // -Pperf_room=16000000 leaves that many blocks of saved pieces loaded, or all of them with =all.
            vmArg("-Djes.perf.room=${findProperty("perf_room") ?: ""}")
            // The mod's own debug log, in build/gametest/logs.
            vmArg("-Djustenoughstructures.debug=true")
            // Tells the tests whether to expect C2ME, so they fail if it didn't load.
            vmArg("-Djes.gametest.c2me=${gameTestMods.c2me}")
            // Likewise FTB Quests, whose tests are skipped in runs without it.
            vmArg("-Djes.gametest.ftbquests=$ftbQuestsInRuns")
            // And Integrated Villages, with -Pintegrated.
            vmArg("-Djes.gametest.integrated=${hasProperty("integrated")}")
            // And Loot Integrations, with -Plootintegrations.
            vmArg("-Djes.gametest.lootintegrations=${gameTestMods.lootIntegrations}")
            // A real instance loads mods sorted by id; the dev game shuffles them. The order decides
            // whether C2ME's hook or JES's runs first, so with C2ME the run uses the real order unless
            // -Pc2me=shuffled.
            if (gameTestMods.c2me && !gameTestMods.shuffled) {
                vmArg("-Dfabric.debug.disableModShuffle=true")
            }
        }
        // Screenshots the browser in a throwaway world, then quits. Its flags are listed in DevRuns.kt.
        register("autoshot") {
            client()
            configName = "Fabric Autoshot"
            source(gametest)
            runDir("build/autoshot")
            vmArg("-Djes.autoshot=screenshots")
            vmArg("-Djes.autoshot.structures=${findProperty("structures") ?: ""}")
            vmArg("-Djes.autoshot.hidden=${!hasProperty("show")}")
            vmArg("-Djes.autoshot.mode=${findProperty("mode") ?: "gallery"}")
            vmArg("-Djes.autoshot.gui=${findProperty("gui") ?: 2}")
            vmArg("-Djustenoughstructures.debug=true")
            programArgs("--width", "${findProperty("width") ?: 1600}", "--height", "${findProperty("height") ?: 900}")
            vmArg("-Djes.autoshot.join=${hasProperty("join")}")
            findProperty("join")?.let { programArgs("--quickPlayMultiplayer", it.toString()) }
            findProperty("username")?.let { programArgs("--username", it.toString()) }
            if (autoshotMods.any) vmArg("-Dfabric.addMods=$autoshotModsDir")
        }
        // Starts a dedicated server, times a build of every structure, then lets crowds of simulated
        // players use the browser and writes how the server held up to build/loadtest/report.md
        // before stopping. -Pplayers=30,60,100 picks the crowds, -Pminutes=3 how long each browses and
        // -Pheap=8G the server's memory.
        // Like any dev server it needs an accepted eula.txt in build/loadtest.
        register("loadTest") {
            server()
            configName = "Fabric Load Test"
            source(gametest)
            runDir("build/loadtest")
            // The dev mods alone take about 3 GB, so the default is 8 GB.
            vmArg("-Xmx${findProperty("heap") ?: "8G"}")
            vmArg("-Djes.loadtest=${findProperty("players") ?: "30,60,100"}")
            vmArg("-Djes.loadtest.minutes=${findProperty("minutes") ?: 3}")
            programArgs("nogui")
        }
    }

    mods {
        register(modId) {
            sourceSet(sourceSets.main.get())
        }
        register("${modId}_gametest") {
            sourceSet(gametest)
        }
    }
}

// Test mod jar for a real Fabric game, so the gallery and scripted runs can use a release build. Never
// shipped, and kept out of build/libs, where publishing picks up jars. It keeps only the mixins a real
// game uses, and on obfuscated versions it's remapped like the mod.
fun Jar.realGameTestMod() {
    from(gametest.output)
    exclude(StandIns.PATHS)
    filesMatching("justenoughstructures_gametest.mixins.json") {
        val config = RealGameMixins()
        filter { line -> config.line(line) }
    }
}
if (loomx.isUnobfuscated) {
    tasks.register<Jar>("gametestJar") {
        realGameTestMod()
        archiveClassifier = "gametest"
        destinationDirectory = layout.buildDirectory.dir("testlibs")
    }
} else {
    val gametestDevJar = tasks.register<Jar>("gametestDevJar") {
        realGameTestMod()
        archiveClassifier = "gametest-dev"
        destinationDirectory = layout.buildDirectory.dir("devlibs")
    }
    tasks.register<net.fabricmc.loom.task.RemapJarTask>("gametestJar") {
        inputFile = gametestDevJar.flatMap { it.archiveFile }
        // The test mod reaches the game through the mod's own classes, which remapping has to see.
        classpath.from(sourceSets.main.get().output)
        archiveClassifier = "gametest"
        destinationDirectory = layout.buildDirectory.dir("testlibs")
    }
}

java {
    withSourcesJar()
    targetCompatibility = requiredJava
    sourceCompatibility = requiredJava
    toolchain { languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion) }
}

tasks {
    processResources {
        val props = mapOf(
            "version" to version.toString(),
            "mod_id" to modId,
            "mod_name" to modName,
            "description" to modDescription,
            "mod_author" to modAuthor,
            "mc_compat" to prop("mod.mc_compat"),
            "fabric_loader_dep" to prop("mod.fabric_loader_dep"),
            "java_version" to requiredJava.majorVersion,
        )
        props.forEach { (k, v) -> inputs.property(k, v) }
        filesMatching(listOf("fabric.mod.json", "*.mixins.json")) { expand(props) }
        // Entrypoints and suggestions for the mods this node leaves out, by entrypoint and mod id.
        val dropped = buildMap {
            if (!has("jei")) put("jei_mod_plugin", "jei")
            if (!has("emi")) put("emi", "emi")
            if (!has("rei")) put("rei_client", "roughlyenoughitems")
            if (!has("modmenu") || !has("cloth_config")) put("modmenu", "modmenu")
        }
        val unsuggested = dropped.values + listOfNotNull("explorerscompass".takeIf { !has("explorers_compass") },
            "cloth-config".takeIf { !has("cloth_config") }, "ftbquests".takeIf { !has("ftbquests") })
        inputs.property("dropped", dropped.keys.joinToString() + "|" + unsuggested.joinToString())
        doLast {
            if (dropped.isEmpty() && unsuggested.isEmpty()) return@doLast
            val file = destinationDir.resolve("fabric.mod.json")
            @Suppress("UNCHECKED_CAST")
            val json = groovy.json.JsonSlurper().parse(file) as MutableMap<String, Any?>
            (json["entrypoints"] as MutableMap<*, *>).keys.removeAll(dropped.keys)
            (json["suggests"] as MutableMap<*, *>).keys.removeAll(unsuggested.toSet())
            file.writeText(groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(json)))
        }
    }

    jar {
        from(rootProject.file("LICENSE")) { rename { "${it}_$modName" } }
        manifest {
            attributes(
                "Specification-Title" to modName,
                "Specification-Vendor" to modAuthor,
                "Specification-Version" to version,
                "Implementation-Title" to "fabric",
                "Implementation-Version" to version,
                "Implementation-Vendor" to modAuthor,
                "Built-On-Minecraft" to mcBuild,
            )
        }
    }

    // A fresh world and mods folder for each run (see DevRuns.kt). Fabric's test server makes the
    // world itself, so here the old one is only deleted.
    named("runGameTest") {
        val world = layout.buildDirectory.dir("gametest/world")
        val mods = layout.buildDirectory.dir("gametest/mods")
        doFirst {
            delete(world)
            gameTestMods.fill(mods.get().asFile)
        }
    }

    // IntelliJ 2026.2 turns the dots in a node's name into underscores when it names modules
    // (JustEnoughStructures.1_20_1-fabric.main), but Loom writes its run configurations for
    // JustEnoughStructures.1.20.1-fabric.main, which then don't run. Once the IDE has imported the
    // project, point them at the name it actually uses.
    named("ideaSyncTask") {
        val ideaDir = rootProject.file(".idea")
        val dotted = "${rootProject.name}.${project.name}."
        val underscored = "${rootProject.name}.${project.name.replace('.', '_')}."
        doLast {
            val modules = File(ideaDir, "modules.xml")
            if (dotted == underscored || !modules.exists() || underscored !in modules.readText()) return@doLast
            File(ideaDir, "runConfigurations").listFiles { f -> f.extension == "xml" }?.forEach { f ->
                val text = f.readText()
                val fixed = text.replace("<module name=\"$dotted", "<module name=\"$underscored")
                if (fixed != text) f.writeText(fixed)
            }
        }
    }

    named("runAutoshot") {
        val dir = layout.buildDirectory.dir("autoshot")
        doFirst {
            prepareAutoshotFolder(dir.get().asFile, modId)
            autoshotMods.fill(autoshotModsDir)
        }
    }

    // A flat world without structures, as previews are built apart from it, and offline, as its
    // players are simulated. The loot index saved beside it is kept, so it's only built once.
    named("runLoadTest") {
        val dir = layout.buildDirectory.dir("loadtest")
        doFirst {
            val root = dir.get().asFile
            delete(File(root, "world"))
            root.mkdirs()
            File(root, "server.properties").writeText(
                "online-mode=false\nlevel-type=minecraft\\:flat\ngenerate-structures=false\nspawn-protection=0\n" +
                    "max-players=200\nview-distance=6\nsimulation-distance=6\nserver-port=25599\nmotd=JES load test\n"
            )
        }
    }

    register<Copy>("buildAndCollect") {
        group = "build"
        description = "Builds the mod jar and copies it to build/libs/{mod version}/"
        from(loomx.modJar.flatMap { it.archiveFile })
        into(rootProject.layout.buildDirectory.dir("libs/$version"))
    }
}
