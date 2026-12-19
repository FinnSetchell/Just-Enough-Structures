package com.finndog.justenoughstructures.gametest;

/**
 * The other mods a game test run was given on purpose, so a test of JES's hooks into one can tell a
 * run without it from a run where it failed to load. -Pc2me gives the run the real C2ME. FTB Quests is
 * in the runs of the builds it has a build for, except NeoForge from 1.21.11 without -Pftbquests. -Pintegrated
 * and -Plootintegrations give a 1.20.1 Fabric run Integrated Villages or Loot Integrations.
 */
public final class TestMods {
    /** The random C2ME gives each world in place of the game's own. */
    public static final String C2ME_RANDOM = "com.ishland.c2me.fixes.worldgen.threading_issues.common.CheckedThreadLocalRandom";

    private TestMods() {
    }

    /** Whether the run was given C2ME. */
    public static boolean c2me() {
        return Boolean.getBoolean("jes.gametest.c2me");
    }

    /** Whether the run was given Integrated Villages, with -Pintegrated. */
    public static boolean integrated() {
        return Boolean.getBoolean("jes.gametest.integrated");
    }

    /** Whether the run was given Loot Integrations, with -Plootintegrations. */
    public static boolean lootIntegrations() {
        return Boolean.getBoolean("jes.gametest.lootintegrations");
    }

    /** Whether the run was given FTB Quests. */
    public static boolean ftbQuests() {
        return Boolean.getBoolean("jes.gametest.ftbquests");
    }
}
