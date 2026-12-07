import java.io.File
import java.security.MessageDigest
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.FileCollection

// Other mods' real jars in a game test run, so the tests of JES's hooks into them run against the
// mods themselves. A stand-in for a mod's class proves nothing about the real one.

/** A mod's file on Modrinth: its project, a version id, and the SHA-512 Modrinth lists for the file. */
class ModrinthFile(val project: String, val version: String, val sha512: String)

/**
 * C2ME per node, for -Pc2me. It ships nested jars, which only load from a mods folder, so it goes in
 * the run's mods folder, not on the dev classpath. Forge has no C2ME.
 */
val c2meForGameTests = mapOf(
    // 0.2.0+alpha.11.18
    "1.20.1-fabric" to ModrinthFile("c2me-fabric", "fyt7FtgA",
        "5068a570cde47f105ec17bde14d0004c5f5d3f73b89d8e23a8ac5955a35f4a0dc59ff1d9e0626bfb29e04a7329dc0e9e089f41d637aff6843a6cd43d0573ece9"),
    // 0.4.0-alpha.0.30
    "1.21.1-fabric" to ModrinthFile("c2me-fabric", "KxcgERSN",
        "6fa50f7d626c0d0f9b877c76a2b176d8d22db17bf0530aa07ddd2a7d2f65a6328eb5326376aa28ae474d6c08610842c975548db4efc253f8386fdaefc60e08db"),
    // 0.4.0-alpha.0.123
    "1.21.1-neoforge" to ModrinthFile("c2me-neoforge", "avwWYPbG",
        "c7c485d856fa0118694ae8484e85a714db92ce7886195dbc355257d59d4254da2ce537ac18da8e05c9786c3a98f70cc5ffdfd089ad23b6822f854d72f3caa62d"),
    // 0.4.0-alpha.0.65
    "26.1.2-fabric" to ModrinthFile("c2me-fabric", "to1sDRnG",
        "15c374f57ce6dc867ed7d3529bed43d2894b33a9f83cb0d73fb45e047ddef84b408bfbee7470b596a0afde4726205aac39a4b3ecc8f60ba7c0fe77e13943d97f"),
    // 0.4.0-alpha.0.100
    "26.1.2-neoforge" to ModrinthFile("c2me-neoforge", "LEHKpyxE",
        "59f78d650877c87d6bd8c938f4cc83fca8633c15596b4f5c0cf65ccd831e43f6ce304ba57f5f87f6a6c27bbde8de332e57f66ef2b0964d82db19a9117c473d30"),
    // 0.4.2-alpha.0.60
    "26.2-fabric" to ModrinthFile("c2me-fabric", "4wjXxrDQ",
        "079ac7da5de422418a599e0fef1963b3094aa010b057582bc25233fa65bd62a5bea8659c7905eabbd4f6943914d56106c5c6ebe011b022a84583a061a99cc2d4"),
    // 0.4.2-alpha.0.98
    "26.2-neoforge" to ModrinthFile("c2me-neoforge", "XpuI7aLS",
        "9f760b83c09e7b02d65ca9742965aeb5129f86758d80a97648b71f7e3b1a2789d5e46d28b62ca5a2ca54697c4e7d4e12936e432db63f27210a39f4c00f228796"),
    // 0.4.2-alpha.0.106
    "26.3-fabric" to ModrinthFile("c2me-fabric", "gKKkuSYc",
        "047ed3fe3869d0185c6d1e94fd1e725b2ad40047e4929f22692090570af28d0075849cb65335b602658859c7d437cce51c94082c0c798617314764cfdc0a1d71"),
    // 0.4.2-alpha.0.105
    "26.3-neoforge" to ModrinthFile("c2me-neoforge", "Y11FDzxb",
        "7680706003eef8405f08e984d7c740de800f7f703f71cfac21be6c2bdd440d4948a5519b1a463e85f0010ea1d550e3c9e68d05ab3ac7d0bf24b32f129494526e"),
)

/**
 * Integrated Villages and what it needs, per node, for -Pintegrated: its pirate village only starts in
 * sight of land, which the game tests of captures check against the real mod. It has builds for
 * 1.20.1 and, on NeoForge, 1.21.1 only. It needs Create, Supplementaries and their libraries; Create
 * and Moonlight ship theirs as nested jars, which only load from a mods folder, so they go in the
 * run's mods folder like C2ME. Forge 1.20.1 has them on the dev classpath instead (integratedMods).
 */
val integratedForGameTests = mapOf(
    "1.20.1-fabric" to listOf(
        // Integrated Villages 1.4.0
        ModrinthFile("integrated-villages", "9W2ZT3W6",
            "4f1aa6180ea0d71a1176930290361411a9fe2a7baad10017b16009f205999c5650e3a12bd79e0067bb1d3584b9e5e703bd197bcdabebf850e9b216cbf810e52a"),
        // Integrated API 1.10.1
        ModrinthFile("integrated-api", "CuWgobzR",
            "ca7c08fd9df00d22ecbff5e57bb2d840c516977facb160d26b55baa5f6093ecf03cedb2792e4929649167e1dd9100bcb8043ba89aff3fca6b2b03f4ab9aa8282"),
        // Create 6.0.8.1
        ModrinthFile("create-fabric", "HAqwA6X1",
            "6edaddb93bc87bf8204376d3ceddd3e3dfec1d716556a5925802f2ade59ce5a660ded50088fa94188842ff83fc29445363dfa5d423e425b1574092833b6fa896"),
        // Supplementaries 3.1.45
        ModrinthFile("supplementaries", "EyaXbzzW",
            "9838316b124d83be437b8b787c829e1e3038fc347bb1fbdbfcb2628801178eecb5488d76f1a9cef096fffea682422c795864df338f1b608bc140faacec8d4451"),
        // Moonlight 2.16.39
        ModrinthFile("moonlight", "AHGZEddk",
            "5739d67ff807c3a766c9a2261964d0c17c2bb36ed97b85f60ebbacca4509655f797aeeb37263c4d99cdce9c6399f26915a4d3aa2fae3681c996bef6b4969d631"),
        // MidnightLib 1.9.3
        ModrinthFile("midnightlib", "rXX4FCV8",
            "a35f2fb5f186622c437afbff5887a67191453926f187455216302647a9b2699c8e3fc1c9152deda1dd02f212a7986f50daf6fe3fe53e5d57baaab3b468e11f05"),
        // Cloth Config 11.1.136
        ModrinthFile("cloth-config", "2xQdCMyG",
            "2da85c071c854223cc30c8e46794391b77e53f28ecdbbde59dc83b3dbbdfc74be9e68da9ed464e7f98b4361033899ba4f681ebff1f35edc2c60e599a59796f1c"),
    ),
    "1.21.1-neoforge" to listOf(
        // Integrated Villages 1.4.0
        ModrinthFile("integrated-villages", "dEgwYC3Z",
            "f58e5b86b12503b29aa24e2b75ba24fa00343ecbba116b9e2b19137b16d44969f9602c8ae97c3dc728c1b3fbd612f2db35d127fed7bd462f0c422385ca2fa50a"),
        // Integrated API 1.10.1
        ModrinthFile("integrated-api", "wXucvJM3",
            "12592aa6048ca00dad61fe5869e6c1ca8e73df90cc4682f9dadf73b63bdda12c1d4fb804065f5af952b0457c95b755fdd8963f20c0e489f835b7076f07cc50d4"),
        // Create 6.0.10
        ModrinthFile("create", "UjX6dr61",
            "11cc8fc049d2f67f6548c7abfada6b82a3adb5c7ca410a742de04bbca76e03862c518721b88d806f6e6d768a4d68531fdb903a85859b25d1484d550cc7bafd4b"),
        // Supplementaries 4.1.4
        ModrinthFile("supplementaries", "JuYIXjpy",
            "13bee8c952bdcd3ad646da308b0b919be4bb35e19e33481cb9281d67279e63a638213a7064c0528709e4aceec2dea197ea360f0b4b83702e65b28f597bee7e96"),
        // Moonlight 3.9.3
        ModrinthFile("moonlight", "QApXKOnl",
            "913510c30b29ebde574e87ebfd8a280b60458c108d4d79498cddf96797585c53b664cdf39f70c9d97054c51f5401fed57afba1fde376e8cc5c568303713e8187"),
    ),
)

/**
 * The same on Forge 1.20.1, as Modrinth dependencies: its development game runs on other names than
 * the jars are built for, and ModDevGradle only renames what is on the classpath. Integrated Villages
 * 1.4.0, Integrated API 1.10.1, Create 6.0.8, Supplementaries 3.1.45, Moonlight 2.16.39.
 */
val integratedForForge = mapOf(
    "1.20.1-forge" to listOf("integrated-villages:ontQ5D9D", "integrated-api:JJrPQ92w", "create:8amzvn9x",
        "supplementaries:geO7x6Vi", "moonlight:rF6052yd"),
)

/**
 * Forge 1.20.1's Integrated Villages for runs with -Pintegrated, as Modrinth dependencies, or none.
 * The tests are told it was asked for (jes.gametest.integrated) and fail if it didn't load.
 */
fun integratedMods(project: Project): List<String> =
    if (project.hasProperty("integrated")) integratedForForge[project.name].orEmpty() else listOf()

/**
 * The other mods a node's game test run was asked for. -Pc2me gives it the real C2ME, loaded in the
 * order a real Fabric instance loads mods in, sorted by id; -Pc2me=shuffled leaves the development
 * game's own random order, which on Fabric changes from run to run. Without it the run has none.
 */
class GameTestMods(project: Project) {
    private val node = project.name
    private val asked = project.findProperty("c2me")?.toString()

    /**
     * True when -Pc2me is set, unless it's false. Passed to the tests as jes.gametest.c2me, and they
     * fail if C2ME isn't loaded.
     */
    val c2me = asked != null && asked != "false"

    /** Whether Fabric's development game is left to shuffle the mods it loads. */
    val shuffled = asked == "shuffled"

    private val integrated = project.hasProperty("integrated")
    private val pinned = c2meForGameTests[node]

    /** Each mod for the mods folder with its jar. */
    private val files: List<Pair<ModrinthFile, FileCollection>> =
        ((if (c2me && pinned != null) listOf(pinned) else listOf()) + (if (integrated) integratedForGameTests[node].orEmpty() else listOf()))
            .map { file ->
                file to project.configurations.detachedConfiguration(project.dependencies.create("maven.modrinth:${file.project}:${file.version}"))
                    .apply { isTransitive = false }
            }

    /**
     * Puts them in the run's mods folder, which holds nothing else, so a run never finds what the one
     * before it was given. Each jar is checked against the hash Modrinth lists for it first.
     */
    fun fill(folder: File) {
        if (c2me && pinned == null) {
            throw GradleException("C2ME has no build for $node, so its game tests can't have it")
        }
        if (!folder.deleteRecursively() || !folder.mkdirs()) {
            throw GradleException("Couldn't clear $folder")
        }
        for ((file, jars) in files) {
            for (jar in jars) {
                val sha512 = MessageDigest.getInstance("SHA-512").digest(jar.readBytes()).joinToString("") { "%02x".format(it) }
                if (sha512 != file.sha512) {
                    throw GradleException("$jar isn't the file Modrinth lists for ${file.project} ${file.version}")
                }
                jar.copyTo(File(folder, jar.name))
            }
        }
    }
}
