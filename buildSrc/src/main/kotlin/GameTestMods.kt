import java.io.File
import java.net.URI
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
    // 0.4.0-alpha.0.28
    "1.21.11-fabric" to ModrinthFile("c2me-fabric", "j1RWyU0M",
        "035f1722ea7b23e8a78d28f159d57cae89222f64e611230f452095f4f9d023ebdacd0fb89f03ebd04581642f134ed284e4d82f376706e8835711771bb27f9e3e"),
    // 0.3.6+alpha.0.80
    "1.21.11-neoforge" to ModrinthFile("c2me-neoforge", "Uj6j6SzR",
        "08e506b04fb7d44298c11c65709fcf42127d512040dc956d0e28e490cbfa134683b2fbf53e77e247104093f0423b5df0c7f6ec7db202bea8cd9adc148a277376"),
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
    // 0.4.2-alpha.0.159
    "26.4-fabric" to ModrinthFile("c2me-fabric", "2OBXCS1e",
        "cd15c4396b1b947ce2979df2f17afee6fa7e40135ceb8268451b20bfd46432a4736860865da166a7acca41f234b1fe77016a2ff9d177124e54586791487dc4ae"),
    // 0.4.2-alpha.0.115
    "26.4-neoforge" to ModrinthFile("c2me-neoforge", "AtB6N7CB",
        "44033affbf67fd842974aefb02f4835a0df6d56441233a73af9f49189f2e086e03b662e247e169e0ebfe2a9d61dd10a6c44aa1d2dd9d81ffc8e7d5a3fa3933aa"),
)

/**
 * Integrated Villages and what it needs, for -Pintegrated: its pirate village only starts in sight
 * of land, which the game tests of captures check against the real mod. On 1.20.1 Fabric only, where
 * it was reported and most players are. It needs Create, Supplementaries and their libraries, which
 * Create and Moonlight ship as nested jars that only load from a mods folder, so they go in the run's
 * mods folder like C2ME. The run then has only its own tests (IntegratedOnlyMixin), and the tests are
 * told it was asked for (jes.gametest.integrated) and fail if it didn't load.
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
)

/**
 * A mod's file on CurseForge, for mods that aren't on Modrinth: its download link and the SHA-512 of
 * the file, which is the copy in the 1.20.1 Fabric modpack Prominence II, as CurseForge lists only an
 * MD5 and a SHA-1.
 */
class CurseForgeFile(val url: String, val sha512: String) {
    val name = url.substringAfterLast('/')
}

/**
 * Loot Integrations and the library it needs, for -Plootintegrations: JES makes it roll afresh in
 * JES's rolls, which the game tests check against the real mod. On 1.20.1 Fabric only, where it was
 * reported and most players are. It isn't on Modrinth. Its game tests' stand-ins for it are left out
 * of the run, and like -Pintegrated the run has only its own tests (IntegratedOnlyMixin).
 */
val lootIntegrationsForGameTests = mapOf(
    "1.20.1-fabric" to listOf(
        // Loot Integrations 4.9
        CurseForgeFile("https://mediafilez.forgecdn.net/files/9815/129/lootintegrations-fabric-1.20.1-4.9.jar",
            "0ac67d543fe2bebd4cb5d2ce43242e10379402b892ea1bacbd49266720531b54db2e45120a5c477963d8f627245fe43116c675ea338d40a2e0998a14fca4f2d3"),
        // Cupboard 4.2
        CurseForgeFile("https://mediafilez.forgecdn.net/files/8888/918/cupboard-fabric-1.20.1-4.2.jar",
            "c580b8780f6e054ad6b2a377cc5c58c816eca747f76e47385dd7aa4ec201d0f82be436b05c88198301dc34bd080c54d8550efc5afd6323d5fb03525d41e1d797"),
    ),
)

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

    /** Whether -Plootintegrations gives the run Loot Integrations. */
    val lootIntegrations = project.hasProperty("lootintegrations")
    private val curseForge = if (lootIntegrations) lootIntegrationsForGameTests[node].orEmpty() else listOf()
    /** Where files from CurseForge are kept between runs. */
    private val downloads = File(project.gradle.gradleUserHomeDir, "caches/jes-gametest-mods")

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
        if (lootIntegrations && curseForge.isEmpty()) {
            throw GradleException("Loot Integrations' game tests run on 1.20.1-fabric only, not $node")
        }
        if (!folder.deleteRecursively() || !folder.mkdirs()) {
            throw GradleException("Couldn't clear $folder")
        }
        for ((file, jars) in files) {
            for (jar in jars) {
                if (sha512(jar.readBytes()) != file.sha512) {
                    throw GradleException("$jar isn't the file Modrinth lists for ${file.project} ${file.version}")
                }
                jar.copyTo(File(folder, jar.name))
            }
        }
        for (file in curseForge) {
            val jar = File(downloads, file.name)
            if (!jar.exists() || sha512(jar.readBytes()) != file.sha512) {
                val bytes = URI(file.url).toURL().openStream().use { it.readBytes() }
                if (sha512(bytes) != file.sha512) {
                    throw GradleException("${file.url} isn't the file its hash was taken from")
                }
                jar.parentFile.mkdirs()
                jar.writeBytes(bytes)
            }
            jar.copyTo(File(folder, jar.name))
        }
    }

    private fun sha512(bytes: ByteArray) = MessageDigest.getInstance("SHA-512").digest(bytes).joinToString("") { "%02x".format(it) }
}
