package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.JustEnoughStructures;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
//? if <1.21.11 {
import java.util.Collection;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.TestFunction;
//?}

/**
 * Every game test, which each loader's test mod registers: Fabric through its fabric-gametest
 * entrypoint, Forge and NeoForge by the annotations here, and from 1.21.11 Forge through ForgeGameTests
 * and NeoForge through NeoForgeGameTests. Each test runs in an empty 8x8x8 structure.
 */
//? if forge && <1.21 {
/*@net.minecraftforge.gametest.GameTestHolder("justenoughstructures_gametest")
@net.minecraftforge.gametest.PrefixGameTestTemplate(false)
*///?} else if forge && <1.21.11 {
/*@net.minecraftforge.gametest.GameTestHolder("justenoughstructures_gametest")
*///?} else if forge {
/*// Forge from 26.1 names each test after its method, in the test mod's namespace.
@net.minecraftforge.gametest.GameTestNamespace("justenoughstructures_gametest")
@net.minecraftforge.gametest.GameTestDontPrefix
*///?} else if neoforge && <1.21.11 {
/*@net.neoforged.neoforge.gametest.GameTestHolder("justenoughstructures_gametest")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
*///?}
public final class JesGameTests {
    //? if fabric {
    private static final String EMPTY_STRUCTURE = "fabric-gametest-api-v1:empty";
    private static final String EMPTY_STRUCTURE_ID = EMPTY_STRUCTURE;
    //?} else if forge && >=1.21 {
    /*// Forge 1.21 puts the holder's name in front of a template, unless it's given with its namespace.
    private static final String EMPTY_STRUCTURE = "justenoughstructures_gametest:empty";
    private static final String EMPTY_STRUCTURE_ID = EMPTY_STRUCTURE;
    *///?} else if neoforge && >=1.21.11 {
    /*// NeoForge from 26.1 takes it as it is.
    private static final String EMPTY_STRUCTURE = "justenoughstructures_gametest:empty";
    private static final String EMPTY_STRUCTURE_ID = EMPTY_STRUCTURE;
    *///?} else {
    /*// Forge and NeoForge put the holder's namespace in front of a test's template, but not a generated test's.
    private static final String EMPTY_STRUCTURE = "empty";
    private static final String EMPTY_STRUCTURE_ID = "justenoughstructures_gametest:empty";
    *///?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void modIsLoaded(GameTestHelper helper) {
        helper.assertTrue(JustEnoughStructures.modVersions().containsKey(JustEnoughStructures.MOD_ID), "mod not loaded");
        helper.succeed();
    }

    //? if >=1.21.11 {
    /*// From 26.1 each test is a method of its own, so the vanilla structures are captured in one test, one a tick.
    @GameTest(structure = EMPTY_STRUCTURE, environment = "justenoughstructures_gametest:capture", maxTicks = 200)
    public void captureEveryVanillaStructure(GameTestHelper helper) {
        CaptureTests.capturesEveryVanillaStructure(helper);
    }
    *///?} else {
    @GameTestGenerator
    public Collection<TestFunction> captureEveryVanillaStructure() {
        return CaptureTests.VANILLA.stream()
                .map(name -> new TestFunction("capture", "capture_" + name, EMPTY_STRUCTURE_ID, 200, 0L, true,
                        helper -> CaptureTests.capturesVanillaStructure(helper, name)))
                .toList();
    }
    //?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void capturesReachPastTheMiddleChunks(GameTestHelper helper) {
        CaptureTests.capturesReachPastTheMiddleChunks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void integratedPirateVillagePreviews(GameTestHelper helper) {
        IntegratedVillagesTests.pirateVillagePreviews(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void integratedAirshipVillagePreviews(GameTestHelper helper) {
        IntegratedVillagesTests.airshipVillagePreviews(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void lootSetByStructureCodeIsCaptured(GameTestHelper helper) {
        CaptureTests.lootSetByStructureCodeIsCaptured(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void sameSeedGivesSameSnapshot(GameTestHelper helper) {
        CaptureTests.sameSeedGivesSameSnapshot(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void captureLeavesTheWorldAlone(GameTestHelper helper) {
        CaptureTests.captureLeavesTheWorldAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void parallelCapturesMatchSerialOnes(GameTestHelper helper) {
        CaptureTests.parallelCapturesMatchSerialOnes(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void backgroundCapturesStopForPreviews(GameTestHelper helper) {
        CaptureTests.backgroundCapturesStopForPreviews(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void unwantedCapturesStop(GameTestHelper helper) {
        CaptureTests.unwantedCapturesStop(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void worldRandomIsTheCapturesWhilePlacing(GameTestHelper helper) {
        CaptureTests.worldRandomIsTheCapturesWhilePlacing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void outOfMemoryTheGameOnlyLogsIsNoticed(GameTestHelper helper) {
        CaptureTests.outOfMemoryTheGameOnlyLogsIsNoticed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void otherModsErrorsStillReachTheLog(GameTestHelper helper) {
        CaptureTests.otherModsErrorsStillReachTheLog(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void unknownStructureFailsCleanly(GameTestHelper helper) {
        CaptureTests.unknownStructureFailsCleanly(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void hangingStructuresFindTheNetherRoof(GameTestHelper helper) {
        CaptureTests.hangingStructuresFindTheNetherRoof(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void gridStructuresFindTheirChunks(GameTestHelper helper) {
        CaptureTests.gridStructuresFindTheirChunks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void hillStructuresFindAHill(GameTestHelper helper) {
        CaptureTests.hillStructuresFindAHill(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void turnedOffStructuresSaySo(GameTestHelper helper) {
        CaptureTests.turnedOffStructuresSaySo(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void missingTemplatesAreNamed(GameTestHelper helper) {
        CaptureTests.missingTemplatesAreNamed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void madeUpLayoutsWorkWithBiomeMods(GameTestHelper helper) {
        CaptureTests.madeUpLayoutsWorkWithBiomeMods(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void capturesLeaveFewPiecesLoaded(GameTestHelper helper) {
        CaptureTests.capturesLeaveFewPiecesLoaded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void piecesSavedOverStayLoaded(GameTestHelper helper) {
        CaptureTests.piecesSavedOverStayLoaded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void forgettingDoesntWaitOnALoad(GameTestHelper helper) {
        CaptureTests.forgettingDoesntWaitOnALoad(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void listeningToProcessorsCostsNothing(GameTestHelper helper) {
        CaptureTests.listeningToProcessorsCostsNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void catalogListsEveryVanillaStructure(GameTestHelper helper) {
        ServiceTests.catalogListsEveryVanillaStructure(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void structuresSayIfTheyGenerate(GameTestHelper helper) {
        ServiceTests.structuresSayIfTheyGenerate(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void jesOpenCommand(GameTestHelper helper) {
        ServiceTests.jesOpenCommand(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void snapshotSurvivesTheWire(GameTestHelper helper) {
        ServiceTests.snapshotSurvivesTheWire(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void failedCaptureSurvivesTheWire(GameTestHelper helper) {
        ServiceTests.failedCaptureSurvivesTheWire(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void lootRollsUseTheRealTable(GameTestHelper helper) {
        ServiceTests.lootRollsUseTheRealTable(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void fillSurvivesLootThatThrows(GameTestHelper helper) {
        LootGuardTests.fillSurvivesLootThatThrows(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestRollThatThrowsIsAnswered(GameTestHelper helper) {
        LootGuardTests.chestRollThatThrowsIsAnswered(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void oddsSkipRollsThatThrow(GameTestHelper helper) {
        RollFailureTests.oddsSkipRollsThatThrow(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void oddsSayWhenNoRollWorks(GameTestHelper helper) {
        RollFailureTests.oddsSayWhenNoRollWorks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void rollsGoOnPastOneThatThrows(GameTestHelper helper) {
        RollFailureTests.rollsGoOnPastOneThatThrows(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void rollsKeepEnchantments(GameTestHelper helper) {
        RollFailureTests.rollsKeepEnchantments(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void failedRollsTravel(GameTestHelper helper) {
        RollFailureTests.failedRollsTravel(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void foundInSaysWhenNoRollWorks(GameTestHelper helper) {
        RollFailureTests.foundInSaysWhenNoRollWorks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void treasureMapRollsAreQuick(GameTestHelper helper) {
        ServiceTests.treasureMapRollsAreQuick(helper);
    }

    // A batch of its own: it swaps the server's sender for several ticks, as other tests in the default batch do.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_odds", timeoutTicks = 400)
    public void lootChancesMatchTheGame(GameTestHelper helper) {
        ServiceTests.lootChancesMatchTheGame(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void lootIndexFindsItemsInStructures(GameTestHelper helper) {
        ServiceTests.lootIndexFindsItemsInStructures(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void lootIndexListsPlacedItems(GameTestHelper helper) {
        ServiceTests.lootIndexListsPlacedItems(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void placedItemsLeaveOutFuel(GameTestHelper helper) {
        ServiceTests.placedItemsLeaveOutFuel(helper);
    }

    // A batch of its own, like lootChancesMatchTheGame's: it swaps the server's sender while the odds roll.
    @GameTest(template = EMPTY_STRUCTURE, batch = "found_in_odds", timeoutTicks = 400)
    public void foundInListsWhatChestsGive(GameTestHelper helper) {
        ServiceTests.foundInListsWhatChestsGive(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void foundInRecipesComeFromTheIndex(GameTestHelper helper) {
        ServiceTests.foundInRecipesComeFromTheIndex(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void waitingRowsAreOnePerItem(GameTestHelper helper) {
        ServiceTests.waitingRowsAreOnePerItem(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestItemsComeFromChestLootOnly(GameTestHelper helper) {
        IndexStoreTests.chestItemsComeFromChestLootOnly(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tableHashIgnoresKeyOrder(GameTestHelper helper) {
        TableHashTests.tableHashIgnoresKeyOrder(helper);
    }

    // From 26.3 the game won't load a table that nests itself (the build leaves the test's table out).
    //? if <26.3 {
    @GameTest(template = EMPTY_STRUCTURE)
    public void tableNestingItselfHashes(GameTestHelper helper) {
        TableHashTests.tableNestingItselfHashes(helper);
    }
    //?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void aTableThatCantBeWrittenOutIsRolledAgain(GameTestHelper helper) {
        TableHashTests.aTableThatCantBeWrittenOutIsRolledAgain(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aMissingTableIsRolledOnceUntilItsThere(GameTestHelper helper) {
        TableHashTests.aMissingTableIsRolledOnceUntilItsThere(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tablesHashTheSameTogether(GameTestHelper helper) {
        TableHashTests.tablesHashTheSameTogether(helper);
    }

    // Reloads the server's datapacks, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "table_hash_reload", timeoutTicks = 1200)
    public void tableHashesSurviveAReload(GameTestHelper helper) {
        TableHashTests.tableHashesSurviveAReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void workedOutChancesMatchRolls(GameTestHelper helper) {
        LootMathTests.workedOutChancesMatchRolls(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void workedOutOddsReplaceRolledOnesOnlyWhenTheyFit(GameTestHelper helper) {
        LootMathTests.workedOutOddsReplaceRolledOnesOnlyWhenTheyFit(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void groupFunctionsCountWhereTheGameRunsThem(GameTestHelper helper) {
        EntryFunctionTests.groupFunctionsCountWhereTheGameRunsThem(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void expandedTagFunctionsCountWhereTheGameRunsThem(GameTestHelper helper) {
        EntryFunctionTests.expandedTagFunctionsCountWhereTheGameRunsThem(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void groupPotionsListedWhereTheGameGivesThem(GameTestHelper helper) {
        EntryFunctionTests.groupPotionsListedWhereTheGameGivesThem(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void writesAtOnceToOneFileStayWhole(GameTestHelper helper) {
        SafeFilesTests.writesAtOnceToOneFileStayWhole(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void indexRollsInFullOnlyWhatItCantWorkOut(GameTestHelper helper) {
        LootMathTests.indexRollsInFullOnlyWhatItCantWorkOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void workedOutChancesAreExact(GameTestHelper helper) {
        LootMathTests.workedOutChancesAreExact(helper);
    }

    //? if >=1.21 {
    /*@GameTest(template = EMPTY_STRUCTURE)
    public void conditionsNamedByIdAreRightOrLeftToRolls(GameTestHelper helper) {
        LootMathTests.conditionsNamedByIdAreRightOrLeftToRolls(helper);
    }
    *///?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void lootHooksFoundInModsLists(GameTestHelper helper) {
        LootMathTests.lootHooksFoundInModsLists(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void modifierConditionsReadForChests(GameTestHelper helper) {
        LootModifiersTests.modifierConditionsReadForChests(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void loadedModifiersListed(GameTestHelper helper) {
        LootModifiersTests.loadedModifiersListed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void addTableWorkedOut(GameTestHelper helper) {
        LootModifiersTests.addTableWorkedOut(helper);
    }

    // Holds a loot index build and reloads the server's data, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "kept_odds_build", timeoutTicks = 1200)
    public void keptOddsReadyWhileABuildGoesOn(GameTestHelper helper) {
        KeptOddsTests.keptOddsReadyWhileABuildGoesOn(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void keptOddsAnswerWithoutRolling(GameTestHelper helper) {
        KeptOddsTests.keptOddsAnswerWithoutRolling(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void oddsFromFewRollsAreNotForTheIndex(GameTestHelper helper) {
        KeptOddsTests.oddsFromFewRollsAreNotForTheIndex(helper);
    }

    // A batch of its own: on Fabric it renumbers two items for a moment, which no other test should see.
    // It waits for the loot index, so it has as long as the tests that build the index.
    @GameTest(template = EMPTY_STRUCTURE, batch = "kept_odds_file", timeoutTicks = 6000)
    public void keptOddsReadBackInAnotherWorld(GameTestHelper helper) {
        KeptOddsTests.keptOddsReadBackInAnotherWorld(helper);
    }

    // Builds the loot index again from nothing, so it runs on its own, with as long as the tests that build the index.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_loot", timeoutTicks = 6000)
    public void reloadLootCommandBuildsTheLootIndexAgain(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandBuildsTheLootIndexAgain(helper, false, false);
    }

    // Reloads the server's datapacks, edits a table and builds the loot index again from nothing, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_after_reload", timeoutTicks = 6000)
    public void reloadCommandRightAfterAReloadKeepsOtherSetups(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandRightAfterAReloadKeepsOtherSetups(helper);
    }

    // Builds the loot index again from nothing, with a reload straight after, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_then_reload", timeoutTicks = 6000)
    public void reloadCommandBuildsFromNothingThoughAReloadFollows(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandBuildsFromNothingThoughAReloadFollows(helper);
    }

    // Reads other settings and builds the loot index again from nothing, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_settings", timeoutTicks = 6000)
    public void reloadCommandReadsTheSettingsAgain(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandReadsTheSettingsAgain(helper);
    }

    // Reads other settings, and builds the loot index again if it doesn't refuse, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_containers", timeoutTicks = 6000)
    public void reloadCommandWaitsForAHandEditedContainerChange(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandWaitsForAHandEditedContainerChange(helper);
    }

    // Reloads the server's datapacks in a task, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_in_a_task", timeoutTicks = 1200)
    public void aReloadRunInATaskIsHandledOnceByItsHook(GameTestHelper helper) {
        KeptOddsTests.aReloadRunInATaskIsHandledOnceByItsHook(helper);
    }

    // The same with the folder the loot index is saved in made read-only, so nothing in it can be deleted.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_unwritable", timeoutTicks = 6000)
    public void reloadLootCommandBuildsAgainWhenFilesCantBeDeleted(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandBuildsTheLootIndexAgain(helper, false, true);
    }

    // Marks a Pack tools change as waiting and then clears what's waiting, as a /reload does, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_waiting")
    public void reloadCommandWaitsForPackToolsChanges(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandWaitsForPackToolsChanges(helper);
    }

    // The same, forgetting the saved first views as well.
    @GameTest(template = EMPTY_STRUCTURE, batch = "reload_command_all", timeoutTicks = 6000)
    public void reloadCommandBuildsEverythingAgain(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandBuildsTheLootIndexAgain(helper, true, false);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void reloadCommandIsForPackToolsUsers(GameTestHelper helper) {
        ReloadCommandTests.reloadCommandIsForPackToolsUsers(helper);
    }

    // Reloads the server's datapacks and stops and starts JES, so it runs on its own. It waits for the
    // loot index twice, so it has as long as the tests that build the index.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edited_table_reload", timeoutTicks = 6000)
    public void editedStructureTableHasItsNewItemsAfterReload(GameTestHelper helper) {
        KeptOddsTests.editedStructureTableHasItsNewItemsAfterReload(helper);
    }

    // Reloads the server's datapacks twice, one with JES's hook kept from it, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "kept_odds_missed_reload", timeoutTicks = 1200)
    public void aReloadThatMissesJesIsCaughtUpWith(GameTestHelper helper) {
        KeptOddsTests.aReloadThatMissesJesIsCaughtUpWith(helper);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "kept_odds_reload", timeoutTicks = 1200)
    public void keptOddsOfAnEditedTableAreNotAnswered(GameTestHelper helper) {
        KeptOddsTests.keptOddsOfAnEditedTableAreNotAnswered(helper);
    }

    // Reloads the server's datapacks twice, with a table and a tag changed, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "kept_odds_nested", timeoutTicks = 1200)
    public void keptOddsFollowNestedTablesAndTags(GameTestHelper helper) {
        KeptOddsTests.keptOddsFollowNestedTablesAndTags(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void rareLootIsNeverShownAsNothing(GameTestHelper helper) {
        ChanceTextTests.rareLootIsNeverShownAsNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void workedOutRareLootIsNeverShownAsNothing(GameTestHelper helper) {
        ChanceTextTests.workedOutRareLootIsNeverShownAsNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void combinedRowsShowEachKind(GameTestHelper helper) {
        KindTests.combinedRowsShowEachKind(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void kindsTravelWithOdds(GameTestHelper helper) {
        KindTests.kindsTravelWithOdds(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void workedOutKindsKeepTheirShare(GameTestHelper helper) {
        KindTests.workedOutKindsKeepTheirShare(helper);
    }

    // Reloads the server's datapacks and brings the loot index up to date, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "chest_kinds", timeoutTicks = 6000)
    public void chestKindsComeFromEnoughRolls(GameTestHelper helper) {
        ChestKindsTests.chestKindsComeFromEnoughRolls(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void indexKnowsPotionsAndNamedBooks(GameTestHelper helper) {
        KindTests.indexKnowsPotionsAndNamedBooks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void removedItemsLeaveLoot(GameTestHelper helper) {
        RemovedItemsTests.removedItemsLeaveLoot(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void listsWhatLootIntegrationsAdds(GameTestHelper helper) {
        LootIntegrationsTests.listsWhatLootIntegrationsAdds(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void jesRollsPutLootIntegrationsBack(GameTestHelper helper) {
        LootIntegrationsTests.jesRollsPutLootIntegrationsBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void otherLootIntegrationsAreLeftAlone(GameTestHelper helper) {
        LootIntegrationsTests.otherLootIntegrationsAreLeftAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void realLootIntegrationsRollsAfreshForChances(GameTestHelper helper) {
        RealLootIntegrationsTests.rollsAfreshForChances(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void realLootIntegrationsChestsAfterJesRollsAreUnchanged(GameTestHelper helper) {
        RealLootIntegrationsTests.chestsAfterJesRollsAreUnchanged(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void containerNamesAreNeverMadePlural(GameTestHelper helper) {
        ChanceTextTests.containerNamesAreNeverMadePlural(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chancesIgnoreTheComputersLanguage(GameTestHelper helper) {
        ChanceTextTests.chancesIgnoreTheComputersLanguage(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void langFileHasEachKeyOnce(GameTestHelper helper) {
        LangFileTests.langFileHasEachKeyOnce(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void everyKeyInTheCodeIsInTheLangFile(GameTestHelper helper) {
        LangFileTests.everyKeyInTheCodeIsInTheLangFile(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void flyHintSaysHowToStopFirst(GameTestHelper helper) {
        LangFileTests.flyHintSaysHowToStopFirst(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void savedLootIndexReadsBack(GameTestHelper helper) {
        ServiceTests.savedLootIndexReadsBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void snapshotsInAnyOrderSurviveTheWire(GameTestHelper helper) {
        ServiceTests.snapshotsInAnyOrderSurviveTheWire(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void savedFirstViewsReadBack(GameTestHelper helper) {
        ServiceTests.savedFirstViewsReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyFirstViewsAreSaved(GameTestHelper helper) {
        ServiceTests.onlyFirstViewsAreSaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void bigStructuresPicturesUseBiggerBlocks(GameTestHelper helper) {
        ServiceTests.bigStructuresPicturesUseBiggerBlocks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void picturesAreLighter(GameTestHelper helper) {
        ServiceTests.picturesAreLighter(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void keptPreviewsReadBack(GameTestHelper helper) {
        ServiceTests.keptPreviewsReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void keptPictureCopiesReadBack(GameTestHelper helper) {
        ServiceTests.keptPictureCopiesReadBack(helper);
    }

    // Needs the igloo to stay in the server's memory between asks, so no other test's /reload drops it.
    @GameTest(template = EMPTY_STRUCTURE, batch = "kept_previews", timeoutTicks = 1200)
    public void keptFirstViewsAreNotSentAgain(GameTestHelper helper) {
        ServiceTests.keptFirstViewsAreNotSentAgain(helper);
    }

    // Waits on the thread previews are made on, so it runs with the other tests that do.
    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void previewThatDiesIsAnswered(GameTestHelper helper) {
        PreviewGuardTests.previewThatDiesIsAnswered(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void filesAreWrittenSafely(GameTestHelper helper) {
        ServiceTests.filesAreWrittenSafely(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void requestsAreLimited(GameTestHelper helper) {
        ServiceTests.requestsAreLimited(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void lootIndexFingerprintIsStable(GameTestHelper helper) {
        ServiceTests.lootIndexFingerprintIsStable(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void earlyScanIsPartOfTheFinishedOne(GameTestHelper helper) {
        ScanTests.earlyScanIsPartOfTheFinishedOne(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void partsPlacedNowAndThenAreIndexed(GameTestHelper helper) {
        ScanTests.partsPlacedNowAndThenAreIndexed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void piecesPlacedByCodeBelongToTheirStructure(GameTestHelper helper) {
        ScanTests.piecesPlacedByCodeBelongToTheirStructure(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void layoutsStartTheirRandomsApart(GameTestHelper helper) {
        ScanTests.layoutsStartTheirRandomsApart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void hiddenStructuresLeaveTheLootIndex(GameTestHelper helper) {
        ServiceTests.hiddenStructuresLeaveTheLootIndex(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void compassOnlySearchesWhereItCould(GameTestHelper helper) {
        CompassTests.compassOnlySearchesWhereItCould(helper);
    }

    //? if ftbquests {
    @GameTest(template = EMPTY_STRUCTURE)
    public void findStructureTasksNameWhatTheyAskFor(GameTestHelper helper) {
        if (TestMods.ftbQuests()) {
            FtbQuestsTests.findStructureTasksNameWhatTheyAskFor(helper);
        } else {
            helper.succeed();
        }
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void taskButtonMakesTheCallsTheLinkWraps(GameTestHelper helper) {
        if (TestMods.ftbQuests()) {
            FtbQuestsTests.taskButtonMakesTheCallsTheLinkWraps(helper);
        } else {
            helper.succeed();
        }
    }
    //?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void editsSaveAndReadBack(GameTestHelper helper) {
        OverrideTests.editsSaveAndReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void brokenEditsAreRefused(GameTestHelper helper) {
        OverrideTests.brokenEditsAreRefused(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tableIdsStayInTheFolder(GameTestHelper helper) {
        OverrideTests.tableIdsStayInTheFolder(helper);
    }

    //? if >=1.21 {
    /*@GameTest(template = EMPTY_STRUCTURE)
    public void overridesWithModdedEntriesLoad(GameTestHelper helper) {
        OverrideTests.overridesWithModdedEntriesLoad(helper);
    }
    *///?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void editsNoticeTheirOriginalChanging(GameTestHelper helper) {
        OverrideTests.editsNoticeTheirOriginalChanging(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void formEditsKeepTheRest(GameTestHelper helper) {
        OverrideTests.formEditsKeepTheRest(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void newFunctionsAndConditionsLoad(GameTestHelper helper) {
        OverrideTests.newFunctionsAndConditionsLoad(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void rowsLandWhereTheyAreDragged(GameTestHelper helper) {
        OverrideTests.rowsLandWhereTheyAreDragged(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void idsWithDotsAreOneStep(GameTestHelper helper) {
        OverrideTests.idsWithDotsAreOneStep(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void namesTakeAColourAndAStyle(GameTestHelper helper) {
        TextStyleTests.namesTakeAColourAndAStyle(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tableTypesAreThisVersions(GameTestHelper helper) {
        OverrideTests.tableTypesAreThisVersions(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void mergesMatchEntriesThatHaveNoNameOfTheirOwn(GameTestHelper helper) {
        OverrideTests.mergesMatchEntriesThatHaveNoNameOfTheirOwn(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void whatCantLoadIsNamed(GameTestHelper helper) {
        FaultTests.whatCantLoadIsNamed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void entriesInsideOthersAreListedAndFound(GameTestHelper helper) {
        EntryTreeTests.entriesInsideOthersAreListedAndFound(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void entriesMoveBetweenPools(GameTestHelper helper) {
        EntryTreeTests.entriesMoveBetweenPools(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void copiesGetAnIdAndASequenceOfTheirOwn(GameTestHelper helper) {
        TableCopyTests.copiesGetAnIdAndASequenceOfTheirOwn(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void entriesGiveBackTheirStack(GameTestHelper helper) {
        StackEntryTests.entriesGiveBackTheirStack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void listItemsAreCopiedAndMoved(GameTestHelper helper) {
        OverrideTests.listItemsAreCopiedAndMoved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void changesAreTakenBackAndPutBack(GameTestHelper helper) {
        EditHistoryTests.changesAreTakenBackAndPutBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aNewChangeEndsWhatCouldBePutBack(GameTestHelper helper) {
        EditHistoryTests.aNewChangeEndsWhatCouldBePutBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void oldChangesAreLetGo(GameTestHelper helper) {
        EditHistoryTests.oldChangesAreLetGo(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void newEntriesLoad(GameTestHelper helper) {
        OverrideTests.newEntriesLoad(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void entryKindKeepsItsConditions(GameTestHelper helper) {
        OverrideTests.entryKindKeepsItsConditions(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void groupFunctionsRunOnlyFrom26_3(GameTestHelper helper) {
        OverrideTests.groupFunctionsRunOnlyFrom26_3(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void editorOffersFunctionsWhereTheGameRunsThem(GameTestHelper helper) {
        OverrideTests.editorOffersFunctionsWhereTheGameRunsThem(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void indexReadsTagsAndTablesInTables(GameTestHelper helper) {
        OverrideTests.indexReadsTagsAndTablesInTables(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void entityTypesAreKept(GameTestHelper helper) {
        OverrideTests.entityTypesAreKept(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void whatTheEditorStartsIsKept(GameTestHelper helper) {
        OverrideTests.whatTheEditorStartsIsKept(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void newLootTableEntriesLoad(GameTestHelper helper) {
        OverrideTests.newLootTableEntriesLoad(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void newAttributeModifiersLoad(GameTestHelper helper) {
        OverrideTests.newAttributeModifiersLoad(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void listedWordsLoad(GameTestHelper helper) {
        OverrideTests.listedWordsLoad(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tablesThatNameTablesCheck(GameTestHelper helper) {
        OverrideTests.tablesThatNameTablesCheck(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void mergesKeepBothSidesChanges(GameTestHelper helper) {
        OverrideTests.mergesKeepBothSidesChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void mergesKeepPoolsTheModAdded(GameTestHelper helper) {
        OverrideTests.mergesKeepPoolsTheModAdded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void mergesDropPoolsTheModRemoved(GameTestHelper helper) {
        OverrideTests.mergesDropPoolsTheModRemoved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void removedEditsAreKept(GameTestHelper helper) {
        OverrideTests.removedEditsAreKept(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void brokenOverridesAreLeftOut(GameTestHelper helper) {
        OverrideTests.brokenOverridesAreLeftOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void draftsRollBeforeSaving(GameTestHelper helper) {
        OverrideTests.draftsRollBeforeSaving(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void olderDraftsAreSkipped(GameTestHelper helper) {
        OverrideTests.olderDraftsAreSkipped(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void editorShapeRoundTrips(GameTestHelper helper) {
        OverrideTests.editorShapeRoundTrips(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void typedFunctionsStay(GameTestHelper helper) {
        OverrideTests.typedFunctionsStay(helper);
    }

    /**
     * On Forge and NeoForge, JES asks Modrinth's update feed for new versions, and its version is
     * written the way the feed writes this build's (1.3.0-forge-1.20.1), as the game compares the two.
     */
    @GameTest(template = EMPTY_STRUCTURE)
    public void versionMatchesUpdateFeed(GameTestHelper helper) {
        //? if >=1.21.11 {
        /*String game = net.minecraft.SharedConstants.getCurrentVersion().name();
        *///?} else {
        String game = net.minecraft.SharedConstants.getCurrentVersion().getName();
        //?}
        String feed = "https://api.modrinth.com/updates/just-enough-structures/forge_updates.json";
        //? if forge {
        /*matchesFeed(helper, net.minecraftforge.fml.ModList.get().getModContainerById(JustEnoughStructures.MOD_ID).orElseThrow().getModInfo().getUpdateURL(), feed, "forge", game);
        *///?}
        //? if neoforge {
        /*matchesFeed(helper, net.neoforged.fml.ModList.get().getModContainerById(JustEnoughStructures.MOD_ID).orElseThrow().getModInfo().getUpdateURL(), feed + "?neoforge=only", "neoforge", game);
        *///?}
        helper.succeed();
    }

    private static void matchesFeed(GameTestHelper helper, java.util.Optional<java.net.URL> url, String feed, String loader, String game) {
        helper.assertTrue(url.map(u -> u.toString().equals(feed)).orElse(false), "JES's update feed is " + url + ", not " + feed);
        String version = JustEnoughStructures.modVersions().get(JustEnoughStructures.MOD_ID);
        helper.assertTrue(version != null && version.endsWith("-" + loader + "-" + game), "JES's version " + version + " isn't written as Modrinth's for " + loader + " " + game);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_override_reload", timeoutTicks = 1200)
    public void editsApplyOnReload(GameTestHelper helper) {
        OverrideTests.editsApplyOnReload(helper);
    }

    // A batch of its own: it reloads the server's datapacks twice, makes the overworld rain and swaps
    // the server's sender.
    @GameTest(template = EMPTY_STRUCTURE, batch = "roll_level", timeoutTicks = 1200)
    public void lootIsRolledInTheOverworld(GameTestHelper helper) {
        RollLevelTests.lootIsRolledInTheOverworld(helper);
    }

    // A batch of its own: its ticks take most of a tick's length, and the work it gives the server never ends.
    @GameTest(template = EMPTY_STRUCTURE, batch = "spare_time", timeoutTicks = 1200)
    public void workThatNeverEndsLeavesTheServerItsTicks(GameTestHelper helper) {
        SpareTimeTests.workThatNeverEndsLeavesTheServerItsTicks(helper);
    }

    // A batch of its own: its ticks take longer than a tick's length.
    @GameTest(template = EMPTY_STRUCTURE, batch = "spare_time_busy", timeoutTicks = 200)
    public void workStillFinishesOnABusyServer(GameTestHelper helper) {
        SpareTimeTests.workStillFinishesOnABusyServer(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void impossibleLocateIsQuick(GameTestHelper helper) {
        ServiceTests.impossibleLocateIsQuick(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void locateLooksInOtherDimensions(GameTestHelper helper) {
        ServiceTests.locateLooksInOtherDimensions(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void teleportLandsSomewhereSafe(GameTestHelper helper) {
        ServiceTests.teleportLandsSomewhereSafe(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyOperatorsCanTeleport(GameTestHelper helper) {
        ServiceTests.onlyOperatorsCanTeleport(helper);
    }

    // Captures everything installed and times it; does nothing without -Pperf. Long timeout for
    // the batch it holds up, although the body runs in one go on the server thread.
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 72000)
    public void captureEveryStructure(GameTestHelper helper) {
        PerfTests.captureEveryStructure(helper);
    }

    // Times the loot index's starts; does nothing without -Pperf=scan_keys. It builds the index from
    // nothing four times, so it runs on its own with a long timeout.
    @GameTest(template = EMPTY_STRUCTURE, batch = "perf_scan_keys", timeoutTicks = 72000)
    public void scanKeys(GameTestHelper helper) {
        PerfTests.scanKeys(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void unknownLootTableIsEmpty(GameTestHelper helper) {
        ServiceTests.unknownLootTableIsEmpty(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void browserStateSurvivesARestart(GameTestHelper helper) {
        SettingsTests.browserStateSurvivesARestart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void playerNotesSurviveARestart(GameTestHelper helper) {
        SettingsTests.playerNotesSurviveARestart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void failuresPlayersNoticeReachTheGameLog(GameTestHelper helper) {
        GameLogTests.failuresPlayersNoticeReachTheGameLog(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestLootSettingSurvivesARestart(GameTestHelper helper) {
        ChestLootTabsTests.chestLootSettingSurvivesARestart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestLootSettingPicksTheRightTabs(GameTestHelper helper) {
        ChestLootTabsTests.chestLootSettingPicksTheRightTabs(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestLootSettingTellsTheViewers(GameTestHelper helper) {
        ChestLootTabsTests.chestLootSettingTellsTheViewers(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void commandOnlySurvivesARestart(GameTestHelper helper) {
        ChestLootTabsTests.commandOnlySurvivesARestart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void commandOnlyLeavesTheViewersAlone(GameTestHelper helper) {
        ChestLootTabsTests.commandOnlyLeavesTheViewersAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewerButtonSitsBesideEmisButtons(GameTestHelper helper) {
        ViewerButtonTests.viewerButtonSitsBesideEmisButtons(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewerButtonSitsBesideReisFavouritesButton(GameTestHelper helper) {
        ViewerButtonTests.viewerButtonSitsBesideReisFavouritesButton(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewerButtonSitsBesideJeisButtons(GameTestHelper helper) {
        ViewerButtonTests.viewerButtonSitsBesideJeisButtons(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewerButtonFlagsSurviveARestart(GameTestHelper helper) {
        ViewerButtonTests.viewerButtonFlagsSurviveARestart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestLootPagesListEachTablesStructures(GameTestHelper helper) {
        ChestLootPagesTests.chestLootPagesListEachTablesStructures(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestLootPagesFollowTheSetting(GameTestHelper helper) {
        ChestLootPagesTests.chestLootPagesFollowTheSetting(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chestLootPagesNeedEmiLoot(GameTestHelper helper) {
        ChestLootPagesTests.chestLootPagesNeedEmiLoot(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void structureNamesAreKeptInLangFiles(GameTestHelper helper) {
        NameTests.structureNamesAreKeptInLangFiles(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void savedNamesGoOverModsOwn(GameTestHelper helper) {
        NameTests.savedNamesGoOverModsOwn(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void structureNamesComeAfterTheList(GameTestHelper helper) {
        NameTests.structureNamesComeAfterTheList(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void structureTagsComeAfterTheNames(GameTestHelper helper) {
        TagSearchTests.structureTagsComeAfterTheNames(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tagsHoldOnlyListedStructures(GameTestHelper helper) {
        TagSearchTests.tagsHoldOnlyListedStructures(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void tagSearchFindsTheTagsStructures(GameTestHelper helper) {
        TagSearchTests.tagSearchFindsTheTagsStructures(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void serverSettingsReadTheirFile(GameTestHelper helper) {
        SettingsTests.serverSettingsReadTheirFile(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void handEditedFilesTakeTrailingCommas(GameTestHelper helper) {
        SettingsTests.handEditedFilesTakeTrailingCommas(helper);
    }

    // These point the config folder somewhere else, so they run with the other tests that do.
    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void brokenSettingsAreLeftAlone(GameTestHelper helper) {
        SettingsTests.brokenSettingsAreLeftAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void handEditsSurviveAHide(GameTestHelper helper) {
        SettingsTests.handEditsSurviveAHide(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void packToolsFollowTheRules(GameTestHelper helper) {
        SettingsTests.packToolsFollowTheRules(helper);
    }

    // Points the config folder somewhere else, so it runs with the other tests that do.
    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void oldFileWithNamesKeepsAccess(GameTestHelper helper) {
        SettingsTests.oldFileWithNamesKeepsAccess(helper);
    }

    // Points Pack tools' files at a folder of its own, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "patch_fingerprint")
    public void patchFilesChangeTheFingerprint(GameTestHelper helper) {
        PackToolsTests.patchFilesChangeTheFingerprint(helper);
    }

    // These change the server's settings and what's said about the igloo, so they run on their own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void packToolsRulesSaveAndApply(GameTestHelper helper) {
        PackToolsTests.rulesSaveAndApply(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void settingsScreenKeepsWaitingChanges(GameTestHelper helper) {
        PackToolsTests.settingsScreenKeepsWaitingChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void packToolsNotesGoInThePack(GameTestHelper helper) {
        PackToolsTests.structureNotesGoInThePack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void packToolsChangesWaitForReload(GameTestHelper helper) {
        PackToolsTests.changesWaitForReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools")
    public void draftsRollIntoAChest(GameTestHelper helper) {
        PackToolsTests.draftsRollIntoAChest(helper);
    }

    // A batch of its own: for many ticks it swaps the server's sender and changes the server's settings
    // and what's said about the desert pyramid.
    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools_views", timeoutTicks = 1200)
    public void secretLootLeavesSavedFirstViews(GameTestHelper helper) {
        PackToolsTests.secretLootLeavesSavedFirstViews(helper);
    }

    // A batch of its own: it swaps the server's sender until the loot index comes, then hides a structure.
    @GameTest(template = EMPTY_STRUCTURE, batch = "pack_tools_index", timeoutTicks = 6000)
    public void hidingAStructureSendsTheIndexAgain(GameTestHelper helper) {
        PackToolsTests.hidingAStructureSendsTheIndexAgain(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void uploadsAreCapped(GameTestHelper helper) {
        PackToolsTests.uploadsAreCapped(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void serverSettingsWriteBack(GameTestHelper helper) {
        SettingsTests.serverSettingsWriteBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void settingsChangeOneAtATime(GameTestHelper helper) {
        SettingsTests.settingsChangeOneAtATime(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void oldSettingsFilesGainNewSettings(GameTestHelper helper) {
        SettingsTests.oldSettingsFilesGainNewSettings(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void hiddenStructuresStayHidden(GameTestHelper helper) {
        SettingsTests.hiddenStructuresStayHidden(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void locateLevelsComeFromTheSettings(GameTestHelper helper) {
        SettingsTests.locateLevelsComeFromTheSettings(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void structureInfoFilesAreRead(GameTestHelper helper) {
        SettingsTests.structureInfoFilesAreRead(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void hiddenLootLeavesThePreview(GameTestHelper helper) {
        SettingsTests.hiddenLootLeavesThePreview(helper);
    }

    //? if >=1.21 {
    /*@GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void hiddenLootLeavesTrialSpawners(GameTestHelper helper) {
        SettingsTests.hiddenLootLeavesTrialSpawners(helper);
    }
    *///?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void patchesFollowTheirContainer(GameTestHelper helper) {
        ContainerTests.patchesFollowTheirContainer(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void patchesAreChecked(GameTestHelper helper) {
        ContainerTests.patchesAreChecked(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void patchesCanBeTurnedOff(GameTestHelper helper) {
        ContainerTests.patchesCanBeTurnedOff(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void turningChangesOffWaitsForTheReload(GameTestHelper helper) {
        ContainerTests.turningChangesOffWaitsForTheReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void newerPatchFilesAreLeftAlone(GameTestHelper helper) {
        ContainerTests.newerFilesAreLeftAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void lootIndexUpdatesOnlyWhatChanged(GameTestHelper helper) {
        ContainerTests.lootIndexUpdatesOnlyWhatChanged(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void lootIndexTriesTemporaryFailuresAgain(GameTestHelper helper) {
        ContainerTests.lootIndexTriesTemporaryFailuresAgain(helper);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_update", timeoutTicks = 1200)
    public void lootIndexFollowsContainerChanges(GameTestHelper helper) {
        ContainerTests.lootIndexFollowsContainerChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void bigSparseStructuresStayCheap(GameTestHelper helper) {
        GridTests.bigSparseStructuresStayCheap(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void gridMatchesACapturedVillage(GameTestHelper helper) {
        GridTests.gridMatchesACapturedVillage(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void scrollStaysWithinItsContent(GameTestHelper helper) {
        ScrollTests.scrollStaysWithinItsContent(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void scrollRevealsARow(GameTestHelper helper) {
        ScrollTests.scrollRevealsARow(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void thumbFollowsTheScroll(GameTestHelper helper) {
        ScrollTests.thumbFollowsTheScroll(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void barDragsTheList(GameTestHelper helper) {
        ScrollTests.barDragsTheList(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void scrollCanRunPastItsEnd(GameTestHelper helper) {
        ScrollTests.scrollCanRunPastItsEnd(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void indexProgressReadsBack(GameTestHelper helper) {
        MessageTests.indexProgressReadsBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void placedItemsComeAfterTheEarlyMark(GameTestHelper helper) {
        MessageTests.placedItemsComeAfterTheEarlyMark(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void browserSettingsReadBack(GameTestHelper helper) {
        MessageTests.browserSettingsReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void overridesReadBack(GameTestHelper helper) {
        MessageTests.overridesReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void editRepliesReadBack(GameTestHelper helper) {
        MessageTests.editRepliesReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void packToolsRequestsAnswerThemselves(GameTestHelper helper) {
        MessageTests.packToolsRequestsAnswerThemselves(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void locateRepliesReadBack(GameTestHelper helper) {
        MessageTests.locateRepliesReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void locateWaitsAreForgottenOnceOver(GameTestHelper helper) {
        MessageTests.locateWaitsAreForgottenOnceOver(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void locatesWaitBelowOperatorLevel(GameTestHelper helper) {
        MessageTests.locatesWaitBelowOperatorLevel(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void locateWaitReadsWithoutItsLangLine(GameTestHelper helper) {
        MessageTests.locateWaitReadsWithoutItsLangLine(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void openBrowserReadsBack(GameTestHelper helper) {
        MessageTests.openBrowserReadsBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aScanSavedBeforeReadsBack(GameTestHelper helper) {
        SavedLootTests.aScanSavedBeforeReadsBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aScanIsWrittenAsBefore(GameTestHelper helper) {
        SavedLootTests.aScanIsWrittenAsBefore(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aScanKeepsWhatRollsNeverGave(GameTestHelper helper) {
        SavedLootTests.aScanKeepsWhatRollsNeverGave(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void indexLeavesOutRareLoot(GameTestHelper helper) {
        NeverRolledTests.indexLeavesOutRareLoot(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyRollsThatWorkedTakeItemsOut(GameTestHelper helper) {
        NeverRolledTests.onlyRollsThatWorkedTakeItemsOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void indexLeavesOutRareLootOfSlowTables(GameTestHelper helper) {
        NeverRolledTests.indexLeavesOutRareLootOfSlowTables(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void screensNeverGetRareLoot(GameTestHelper helper) {
        NeverRolledTests.screensNeverGetRareLoot(helper);
    }

    // The saved scan is a 1.20.1 Fabric game's.
    //? if fabric && <1.21 {
    @GameTest(template = EMPTY_STRUCTURE)
    public void aScanSavedBeforeIsUpToDate(GameTestHelper helper) {
        SavedLootTests.aScanSavedBeforeIsUpToDate(helper);
    }
    //?}

    @GameTest(template = EMPTY_STRUCTURE)
    public void oddsSavedBeforeReadBack(GameTestHelper helper) {
        SavedLootTests.oddsSavedBeforeReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void savedLootIsKeptUnderTheSameKeys(GameTestHelper helper) {
        SavedLootTests.savedLootIsKeptUnderTheSameKeys(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aBookSometimesEnchantedIsListedBothWays(GameTestHelper helper) {
        EntryFunctionTests.aBookSometimesEnchantedIsListedBothWays(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void aStructureThatFailsForNowIsTriedAgain(GameTestHelper helper) {
        ScanTests.aStructureThatFailsForNowIsTriedAgain(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void aBrokenStructureDoesntEndTheScan(GameTestHelper helper) {
        ScanTests.aBrokenStructureDoesntEndTheScan(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void indexRollsGoOnAfterOneThatBreaks(GameTestHelper helper) {
        LootMathTests.indexRollsGoOnAfterOneThatBreaks(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void savedLootThatCantBeReadOrWrittenIsLeftOut(GameTestHelper helper) {
        SavedLootTests.savedLootThatCantBeReadOrWrittenIsLeftOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void keptChancesThatCantBeReadAreLeftOutAlone(GameTestHelper helper) {
        SavedLootTests.keptChancesThatCantBeReadAreLeftOutAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void requestsWriteTheirBytes(GameTestHelper helper) {
        RequestTests.requestsWriteTheirBytes(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void itemSearchFollowsTheLanguage(GameTestHelper helper) {
        MessageTests.itemSearchFollowsTheLanguage(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void indexOnItsWayIsWaitedFor(GameTestHelper helper) {
        IndexArrivalTests.indexOnItsWayIsWaitedFor(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void firstIndexBeingMadeIsWaitedForLonger(GameTestHelper helper) {
        IndexArrivalTests.firstIndexBeingMadeIsWaitedForLonger(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void indexThatIsntComingIsntWaitedFor(GameTestHelper helper) {
        IndexArrivalTests.indexThatIsntComingIsntWaitedFor(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewersWaitForTheFinishedIndex(GameTestHelper helper) {
        IndexArrivalTests.viewersWaitForTheFinishedIndex(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewerKnowsItShowsAnEarlyIndex(GameTestHelper helper) {
        IndexArrivalTests.viewerKnowsItShowsAnEarlyIndex(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void earlyIndexIsHandedOverAtOnce(GameTestHelper helper) {
        IndexArrivalTests.earlyIndexIsHandedOverAtOnce(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void viewerTakesOnlyANewIndex(GameTestHelper helper) {
        IndexArrivalTests.viewerTakesOnlyANewIndex(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void holdIsKeptAcrossRestarts(GameTestHelper helper) {
        EmiHoldTests.holdIsKeptAcrossRestarts(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void heldReloadIsLetThroughOnce(GameTestHelper helper) {
        EmiHoldTests.heldReloadIsLetThroughOnce(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void earlyMarkComesAfterTheIndex(GameTestHelper helper) {
        IndexStoreTests.earlyMarkComesAfterTheIndex(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void previewsLeaveTheRealWorldAlone(GameTestHelper helper) {
        RealWorldTests.previewsLeaveTheRealWorldAlone(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void capturesGetTheSandboxsGenerator(GameTestHelper helper) {
        RealWorldTests.capturesGetTheSandboxsGenerator(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void chunkGuardCheckWaitsForTheWorld(GameTestHelper helper) {
        RealWorldTests.chunkGuardCheckWaitsForTheWorld(helper);
    }

    // Waits for a chunk to generate and load, which a busy test server can take a while over.
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void chunkGuardCheckAsksAboutALoadedChunk(GameTestHelper helper) {
        RealWorldTests.chunkGuardCheckAsksAboutALoadedChunk(helper);
    }

    // Waits for four threads that are each given a quarter of a second, longer than a test usually gets.
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void structureCodeThatNeverReturnsIsStopped(GameTestHelper helper) {
        RealWorldTests.structureCodeThatNeverReturnsIsStopped(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void spawnerPoolsAreRecorded(GameTestHelper helper) {
        CaptureTests.spawnerPoolsAreRecorded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void containersKnowTheirTemplate(GameTestHelper helper) {
        ContainerTests.containersKnowTheirTemplate(helper);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "container_patch_reload", timeoutTicks = 1200)
    public void patchesApplyOnReload(GameTestHelper helper) {
        ContainerTests.patchesApplyOnReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditsChangeOnlyTheirPalette(GameTestHelper helper) {
        BlockEditTests.blockEditsChangeOnlyTheirPalette(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditsToOneSpotKeepTheLast(GameTestHelper helper) {
        BlockEditTests.blockEditsToOneSpotKeepTheLast(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditOverAStaleOneApplies(GameTestHelper helper) {
        BlockEditTests.blockEditOverAStaleOneApplies(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditOverAChangedSignIsSkipped(GameTestHelper helper) {
        BlockEditTests.blockEditOverAChangedSignIsSkipped(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditOverChangedLootIsSkipped(GameTestHelper helper) {
        BlockEditTests.blockEditOverChangedLootIsSkipped(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockChangesThatDontFitAreRecorded(GameTestHelper helper) {
        MisfitTests.blockChangesThatDontFitAreRecorded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockDataChangesThatDontFitAreRecorded(GameTestHelper helper) {
        MisfitTests.blockDataChangesThatDontFitAreRecorded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void mobChangesThatDontFitAreRecorded(GameTestHelper helper) {
        MisfitTests.mobChangesThatDontFitAreRecorded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void containerChangesThatDontFitAreRecorded(GameTestHelper helper) {
        MisfitTests.containerChangesThatDontFitAreRecorded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void spawnerChangesThatDontFitAreRecorded(GameTestHelper helper) {
        MisfitTests.spawnerChangesThatDontFitAreRecorded(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void checkingFindsGoneAndUnusedPieces(GameTestHelper helper) {
        MisfitTests.checkingFindsGoneAndUnusedPieces(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void packToolsGetsBlockMobAndMisfitChanges(GameTestHelper helper) {
        MisfitTests.packToolsGetsBlockMobAndMisfitChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void packToolsIsSentChangesThatDontFit(GameTestHelper helper) {
        MisfitTests.packToolsIsSentChangesThatDontFit(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void needsLookGroupsByStructure(GameTestHelper helper) {
        MisfitTests.needsLookGroupsByStructure(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void structuresUsingComeFromTheScan(GameTestHelper helper) {
        MisfitTests.structuresUsingComeFromTheScan(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void choicesChangeTheSavedFiles(GameTestHelper helper) {
        MisfitTests.choicesChangeTheSavedFiles(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void choosingTheModsForMobsAndSpawners(GameTestHelper helper) {
        MisfitTests.choosingTheModsForMobsAndSpawners(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void choicesFromPlayersWithoutPackToolsAreRefused(GameTestHelper helper) {
        MisfitTests.choicesFromPlayersWithoutPackToolsAreRefused(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void spotsAreReadFromThePieces(GameTestHelper helper) {
        PieceSpotsTests.spotsAreReadFromThePieces(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void spotsAreSentToPackToolsUsers(GameTestHelper helper) {
        PieceSpotsTests.spotsAreSentToPackToolsUsers(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void uploadsAndPiecesAreAnswered(GameTestHelper helper) {
        MisfitTests.uploadsAndPiecesAreAnswered(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void choicesAndPieceRoundTrip(GameTestHelper helper) {
        MisfitTests.choicesAndPieceRoundTrip(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditOverUnchangedDataApplies(GameTestHelper helper) {
        BlockEditTests.blockEditOverUnchangedDataApplies(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockEditOverOneWithChangedDataApplies(GameTestHelper helper) {
        BlockEditTests.blockEditOverOneWithChangedDataApplies(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void oldBlockEntityDataIsBroughtUpToDate(GameTestHelper helper) {
        BlockEditTests.oldBlockEntityDataIsBroughtUpToDate(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void oldMobDataIsBroughtUpToDate(GameTestHelper helper) {
        BlockEditTests.oldMobDataIsBroughtUpToDate(helper);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "block_patch_reload", timeoutTicks = 1200)
    public void blockEditsApplyOnReload(GameTestHelper helper) {
        BlockEditTests.blockEditsApplyOnReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void spawnerPatchesFollowTheirSpawner(GameTestHelper helper) {
        SpawnerTests.patchesFollowTheirSpawner(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void patchedSpawnersKeepTheirMob(GameTestHelper helper) {
        SpawnerTests.patchedSpawnersKeepTheirMob(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void spawnerPatchesAreChecked(GameTestHelper helper) {
        SpawnerTests.patchesAreChecked(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void spawnerPatchesSurviveTheWire(GameTestHelper helper) {
        SpawnerTests.spawnerPatchesSurviveTheWire(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void spawnerSwitchesAreChecked(GameTestHelper helper) {
        SpawnerTests.switchesAreChecked(helper);
    }

    //? if >=1.21 {
    /*@GameTest(template = EMPTY_STRUCTURE)
    public void trialSpawnerPatchesKeepTheirSettings(GameTestHelper helper) {
        SpawnerTests.trialPatchesKeepTheirSettings(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void spawnersSwitchKind(GameTestHelper helper) {
        SpawnerTests.spawnersSwitchKind(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void piecesBehindPoolAliasesAreScanned(GameTestHelper helper) {
        ScanTests.piecesBehindPoolAliasesAreScanned(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aliasesOfOtherModsAreFollowed(GameTestHelper helper) {
        ScanTests.aliasesOfOtherModsAreFollowed(helper);
    }

    // Loads the lava basin again with a patch, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "spawner_switch", timeoutTicks = 1200)
    public void switchedSpawnersAreCaptured(GameTestHelper helper) {
        SpawnerTests.switchedSpawnersAreCaptured(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void trialSpawnersKnowTheirTemplate(GameTestHelper helper) {
        SpawnerTests.trialSpawnersKnowTheirTemplate(helper);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "spawner_piece_reload", timeoutTicks = 2400)
    public void spawnerChangesReachEveryCopyOfTheirPiece(GameTestHelper helper) {
        SpawnerTests.spawnerChangesReachEveryCopyOfTheirPiece(helper);
    }
    *///?}

    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void spawnersKnowTheirTemplate(GameTestHelper helper) {
        SpawnerTests.spawnersKnowTheirTemplate(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void changedSpawnersDontClaimTheirTemplate(GameTestHelper helper) {
        SpawnerTests.changedSpawnersDontClaimTheirTemplate(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "capture", timeoutTicks = 400)
    public void spawnersGroupByWhatTheyMake(GameTestHelper helper) {
        SpawnerTests.spawnersGroupByWhatTheyMake(helper);
    }

    // Builds the whole loot index, which every other test's previews would wait behind, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_build", timeoutTicks = 6000)
    public void indexIsHandedOutEarlyThenFinished(GameTestHelper helper) {
        IndexStoreTests.indexIsHandedOutEarlyThenFinished(helper);
    }

    // Holds two loot index builds, one cut short and the start after it, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_going_on", timeoutTicks = 2400)
    public void fingerprintIsKnownWhileACutShortBuildGoesOn(GameTestHelper helper) {
        IndexStoreTests.fingerprintIsKnownWhileACutShortBuildGoesOn(helper);
    }

    // Builds the whole loot index twice, cutting the second short, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_resume", timeoutTicks = 12000)
    public void aCutShortBuildIsKept(GameTestHelper helper) {
        IndexStoreTests.aCutShortBuildIsKept(helper);
    }

    // Builds the whole loot index, then stops it and starts it again as opening another world does, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_switch", timeoutTicks = 6000)
    public void progressFromTheLastWorldIsForgotten(GameTestHelper helper) {
        IndexStoreTests.progressFromTheLastWorldIsForgotten(helper);
    }

    // Makes two loot index builds fail, and leaves none going, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_broken", timeoutTicks = 6000)
    public void aFailedBuildSaysSo(GameTestHelper helper) {
        IndexStoreTests.aFailedBuildSaysSo(helper);
    }

    // Generates every vanilla structure without pools, up to 16 layouts each, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "known_loot", timeoutTicks = 3000)
    public void knownLootIsWhatGeneratingFinds(GameTestHelper helper) {
        ScanTests.knownLootIsWhatGeneratingFinds(helper);
    }

    // Builds the whole loot index, sending it after every structure, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_filling", timeoutTicks = 6000)
    public void indexFillsInAsItsBuilt(GameTestHelper helper) {
        IndexStoreTests.indexFillsInAsItsBuilt(helper);
    }

    // Builds the whole loot index with one structure that can't be written out, then starts again, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_unwritable", timeoutTicks = 6000)
    public void aStructureThatCantBeWrittenOutDoesntStopTheIndex(GameTestHelper helper) {
        IndexStoreTests.aStructureThatCantBeWrittenOutDoesntStopTheIndex(helper);
    }

    // Builds the whole loot index, then brings it up to date twice, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_parts", timeoutTicks = 6000)
    public void aModsNewVersionRescansOnlyItsStructures(GameTestHelper helper) {
        IndexStoreTests.aModsNewVersionRescansOnlyItsStructures(helper);
    }

    // Builds the whole loot index, then starts again with its rolls not kept, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_rolled_again", timeoutTicks = 6000)
    public void aSavedScanSendsAnEarlyIndexWhileItsTablesRoll(GameTestHelper helper) {
        IndexStoreTests.aSavedScanSendsAnEarlyIndexWhileItsTablesRoll(helper);
    }

    // Builds the whole loot index, then brings it up to date after a changed input, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_inputs", timeoutTicks = 6000)
    public void aChangedInputRescansOnlyItsStructures(GameTestHelper helper) {
        IndexStoreTests.aChangedInputRescansOnlyItsStructures(helper);
    }

    // Starts building the whole loot index with nobody asking, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "loot_index_unasked", timeoutTicks = 3000)
    public void indexIsBuiltWithoutBeingAsked(GameTestHelper helper) {
        IndexStoreTests.indexIsBuiltWithoutBeingAsked(helper);
    }

    // Builds the whole loot index, then reads it back as the next start does, so it runs on its own.
    @GameTest(template = EMPTY_STRUCTURE, batch = "modified_loot", timeoutTicks = 6000)
    public void lootModifierItemsAreListed(GameTestHelper helper) {
        IndexStoreTests.lootModifierItemsAreListed(helper);
    }

    // Reloads the server's datapacks twice, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "spawner_patch_reload", timeoutTicks = 1200)
    public void spawnerPatchesApplyOnReload(GameTestHelper helper) {
        SpawnerTests.patchesApplyOnReload(helper);
    }

    // The structure edit dimension. Each test that moves players runs on its own, as editing is kept per server.
    @GameTest(template = EMPTY_STRUCTURE)
    public void editDimensionLoads(GameTestHelper helper) {
        EditTests.editDimensionLoads(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyTheEditDimensionCountsAsStable(GameTestHelper helper) {
        EditTests.onlyTheEditDimensionCountsAsStable(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_restore")
    public void editingLeavesThePlayersThingsAlone(GameTestHelper helper) {
        EditTests.editingLeavesThePlayersThingsAlone(helper);
    }

    // Lays a structure out as its preview does, which can take a while on a cold server.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_place", timeoutTicks = 1200)
    public void editPlotsHoldTheOutpostsTemplates(GameTestHelper helper) {
        EditPlaceTests.editPlotsHoldTheOutpostsTemplates(helper);
    }

    // Lays out a village and a bastion, which can take a while on a cold server.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_copy", timeoutTicks = 1200)
    public void editChangesShowInEveryCopy(GameTestHelper helper) {
        EditCopyTests.editChangesShowInEveryCopy(helper);
    }

    // Lays out a village, which can take a while on a cold server.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_copy_chunk", timeoutTicks = 1200)
    public void editChunkWritesShowInEveryCopy(GameTestHelper helper) {
        EditCopyTests.editChunkWritesShowInEveryCopy(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_copy_overlap", timeoutTicks = 1200)
    public void editOverlapsAreNotCopied(GameTestHelper helper) {
        EditCopyTests.editOverlapsAreNotCopied(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_copy_cost", timeoutTicks = 2400)
    public void editCopyCost(GameTestHelper helper) {
        EditCopyTests.editCopyCost(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_save", timeoutTicks = 1200)
    public void editSavesOnlyChangesInsideThePieces(GameTestHelper helper) {
        EditPlaceTests.editSavesOnlyChangesInsideThePieces(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_load")
    public void editLoadTakesTheStructure(GameTestHelper helper) {
        EditPlaceTests.editLoadTakesTheStructure(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_commands", timeoutTicks = 1200)
    public void editCommandsCountUnlockAndDiscard(GameTestHelper helper) {
        EditPlaceTests.editCommandsCountUnlockAndDiscard(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void editOutlineColoursAreAllDifferent(GameTestHelper helper) {
        EditPlaceTests.editOutlineColoursAreAllDifferent(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_outlines", timeoutTicks = 1200)
    public void editPlotsSendPieceOutlines(GameTestHelper helper) {
        EditPlaceTests.editPlotsSendPieceOutlines(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_still", timeoutTicks = 1800)
    public void editPlotsStayStillOverTime(GameTestHelper helper) {
        EditPlaceTests.editPlotsStayStillOverTime(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "random_ticks", timeoutTicks = 400)
    public void randomTicksStillRunElsewhere(GameTestHelper helper) {
        EditPlaceTests.randomTicksStillRunElsewhere(helper);
    }

    // Reloads the server's datapacks, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_reload", timeoutTicks = 2400)
    public void editSavesShowAfterReload(GameTestHelper helper) {
        EditPlaceTests.editSavesShowAfterReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void everyKindSaves(GameTestHelper helper) {
        StructureFileTests.everyKindSaves(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void loadedFilesCanBeSaved(GameTestHelper helper) {
        StructureFileTests.loadedFilesCanBeSaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void brokenStructureFilesAreRefused(GameTestHelper helper) {
        StructureFileTests.brokenEditsAreRefused(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void brokenFilesAreLeftOut(GameTestHelper helper) {
        StructureFileTests.brokenFilesAreLeftOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void copiesAreForOneStructure(GameTestHelper helper) {
        StructureFileTests.copiesAreForOneStructure(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void namedCopiesStay(GameTestHelper helper) {
        StructureFileTests.namedCopiesStay(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void newFilesAreListed(GameTestHelper helper) {
        StructureFileTests.newFilesAreListed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void listsTheOutpostsFiles(GameTestHelper helper) {
        StructureFileTests.listsTheOutpostsFiles(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void linksTheOutpostsPools(GameTestHelper helper) {
        StructureFileTests.linksTheOutpostsPools(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void editsWithoutWhatTheyNameAreLeftOut(GameTestHelper helper) {
        StructureFileTests.editsWithoutWhatTheyNameAreLeftOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void tagsAreJoined(GameTestHelper helper) {
        StructureFileTests.tagsAreJoined(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void tagEntriesAreRead(GameTestHelper helper) {
        StructureFileTests.tagEntriesAreRead(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void editsKeepTheModsTheyNeed(GameTestHelper helper) {
        StructureFileTests.editsKeepTheModsTheyNeed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void savesDontUndoNewerOnes(GameTestHelper helper) {
        StructureFileTests.savesDontUndoNewerOnes(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void listsAreSentWhole(GameTestHelper helper) {
        StructureFileTests.listsAreSentWhole(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void structuresGoWithTheirCopies(GameTestHelper helper) {
        StructureFileTests.structuresGoWithTheirCopies(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void biomeEditsWaitForReload(GameTestHelper helper) {
        StructureFileTests.biomeEditsWaitForReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void namesMissingBeforeStay(GameTestHelper helper) {
        StructureFileTests.namesMissingBeforeStay(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void filesWaitingAreCounted(GameTestHelper helper) {
        StructureFileTests.filesWaitingAreCounted(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void copiesTakeUnsavedChanges(GameTestHelper helper) {
        StructureFileTests.copiesTakeUnsavedChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void changesStayOverTheServers(GameTestHelper helper) {
        StructureEditTests.changesStayOverTheServers(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void actionsLeaveNewerSaves(GameTestHelper helper) {
        StructureFileTests.actionsLeaveNewerSaves(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void mistakesAreToldPlainly(GameTestHelper helper) {
        StructureFileTests.mistakesAreToldPlainly(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void moddedFilesMayLackFields(GameTestHelper helper) {
        StructureFileTests.moddedFilesMayLackFields(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void unreadStructuresMayUseFiles(GameTestHelper helper) {
        StructureFileTests.unreadStructuresMayUseFiles(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void fileRequestsReadBack(GameTestHelper helper) {
        StructureRequestTests.fileRequestsReadBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void fileRequestsAreAnswered(GameTestHelper helper) {
        StructureRequestTests.fileRequestsAreAnswered(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void fileRequestsAreRefused(GameTestHelper helper) {
        StructureRequestTests.fileRequestsAreRefused(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void leftOutEditsSayWhy(GameTestHelper helper) {
        StructureFileTests.leftOutEditsSayWhy(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void editsOfHiddenFilesAreLeftOut(GameTestHelper helper) {
        StructureFileTests.editsOfHiddenFilesAreLeftOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void editsOfSwitchedOffFilesAreLeftOut(GameTestHelper helper) {
        StructureFileTests.editsOfSwitchedOffFilesAreLeftOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void newerFilesAreTakenIn(GameTestHelper helper) {
        StructureEditTests.newerFilesAreTakenIn(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void whatsSavedIsntUnsaved(GameTestHelper helper) {
        StructureEditTests.whatsSavedIsntUnsaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void namedFilesAreSavedFirst(GameTestHelper helper) {
        StructureEditTests.namedFilesAreSavedFirst(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void refusedFilesStayUnsaved(GameTestHelper helper) {
        StructureEditTests.refusedFilesStayUnsaved(helper);
    }

    //? if >=26.3 {
    /*@GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void olderFilesAreRewritten(GameTestHelper helper) {
        StructureFileTests.olderFilesAreRewritten(helper);
    }
    *///?}

    //? if !fabric {
    /*@GameTest(template = EMPTY_STRUCTURE, batch = "structure_files")
    public void loaderBiomeSetsAreRead(GameTestHelper helper) {
        StructureFileTests.loaderBiomeSetsAreRead(helper);
    }
    *///?}

    // Reloads the server's datapacks, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "worldgen_reload", timeoutTicks = 2400)
    public void onlyTagsChangeOnReload(GameTestHelper helper) {
        WorldgenReloadTests.onlyTagsChangeOnReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_saves_kept", timeoutTicks = 1800)
    public void editSavesStayAfterDiscardAndReroll(GameTestHelper helper) {
        EditPlaceTests.editSavesStayAfterDiscardAndReroll(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mob_flags", timeoutTicks = 1200)
    public void editSavedMobsKeepTheirOwnFlags(GameTestHelper helper) {
        EditPlaceTests.editSavedMobsKeepTheirOwnFlags(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_saves_waiting", timeoutTicks = 1200)
    public void editSavesWaitForReload(GameTestHelper helper) {
        EditPlaceTests.editSavesWaitForReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_data", timeoutTicks = 1800)
    public void editBlockDataIsCopiedAndSaved(GameTestHelper helper) {
        EditDataTests.editBlockDataIsCopiedAndSaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list", timeoutTicks = 1800)
    public void editChangesListShowsEachChange(GameTestHelper helper) {
        EditChangesListTests.editChangesListShowsEachChange(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_undo", timeoutTicks = 1800)
    public void editChangesListUndoPutsBack(GameTestHelper helper) {
        EditChangesListTests.editChangesListUndoPutsBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_before", timeoutTicks = 1800)
    public void editChangesListBeforeIsWhatWasSaved(GameTestHelper helper) {
        EditChangesListTests.editChangesListBeforeIsWhatWasSaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_jigsaw", timeoutTicks = 1800)
    public void editChangesListShowsALockedJigsawOnce(GameTestHelper helper) {
        EditChangesListTests.editChangesListShowsALockedJigsawOnce(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_shared", timeoutTicks = 1800)
    public void editChangesListsOfEveryoneEditingStayCurrent(GameTestHelper helper) {
        EditChangesListTests.editChangesListsOfEveryoneEditingStayCurrent(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_built", timeoutTicks = 1200)
    public void editChangesListShowsCodeBuilt(GameTestHelper helper) {
        EditChangesListTests.editChangesListShowsCodeBuilt(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_wire")
    public void editChangesListSurvivesBeingSent(GameTestHelper helper) {
        EditChangesListTests.editChangesListSurvivesBeingSent(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_rows")
    public void editChangesListGroupsRows(GameTestHelper helper) {
        EditChangesListTests.editChangesListGroupsRows(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_sent", timeoutTicks = 1800)
    public void editChangesListIsSentToPackToolsPlayers(GameTestHelper helper) {
        EditChangesListTests.editChangesListIsSentToPackToolsPlayers(helper);
    }

    // Waits for a furnace to smelt an item.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_data_game", timeoutTicks = 2400)
    public void editDataTheGameChangesIsNotCounted(GameTestHelper helper) {
        EditDataTests.editDataTheGameChangesIsNotCounted(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_data_built", timeoutTicks = 1200)
    public void editCodeBuiltChestsHaveTheirLoot(GameTestHelper helper) {
        EditDataTests.editCodeBuiltChestsHaveTheirLoot(helper);
    }

    // Reloads the server's datapacks, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_data_own", timeoutTicks = 2400)
    public void editDataGoesBackToTheModsOwn(GameTestHelper helper) {
        EditDataTests.editDataGoesBackToTheModsOwn(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_respawn", timeoutTicks = 1200)
    public void editBedsKeepTheRespawnPoint(GameTestHelper helper) {
        EditUseTests.editBedsKeepTheRespawnPoint(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_switches", timeoutTicks = 1600)
    public void editBlocksSwitchedOnAreNotChanges(GameTestHelper helper) {
        EditUseTests.editBlocksSwitchedOnAreNotChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_placed_chest", timeoutTicks = 1600)
    public void editPlacedChestsOpen(GameTestHelper helper) {
        EditUseTests.editPlacedChestsOpen(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_rolled", timeoutTicks = 1600)
    public void editRolledLootIsForgotten(GameTestHelper helper) {
        EditOwnChangeTests.editRolledLootIsForgotten(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_hopper", timeoutTicks = 1600)
    public void editHoppersLeaveLootTables(GameTestHelper helper) {
        EditOwnChangeTests.editHoppersLeaveLootTables(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_furnaces", timeoutTicks = 1600)
    public void editFurnacesBurningAreNotChanges(GameTestHelper helper) {
        EditOwnChangeTests.editFurnacesBurningAreNotChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_heads", timeoutTicks = 1600)
    public void editHeadsWithOtherSkinsAreChanges(GameTestHelper helper) {
        EditOwnChangeTests.editHeadsWithOtherSkinsAreChanges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_left_out", timeoutTicks = 1600)
    public void editCopiesLeftOutOfASaveStayUnsaved(GameTestHelper helper) {
        EditOwnChangeTests.editCopiesLeftOutOfASaveStayUnsaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mobs_together", timeoutTicks = 1600)
    public void editMobsStandingTogetherAreToldApart(GameTestHelper helper) {
        EditMobSaveTests.editMobsStandingTogetherAreToldApart(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_spill", timeoutTicks = 1600)
    public void editCopiedBlocksSpillNothing(GameTestHelper helper) {
        EditUseTests.editCopiedBlocksSpillNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_list_mobs", timeoutTicks = 1800)
    public void editMobChangesAreListed(GameTestHelper helper) {
        EditMobSaveTests.editMobChangesAreListed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mob_replaced", timeoutTicks = 1800)
    public void editMobsPutInPlaceOfAnotherAreKept(GameTestHelper helper) {
        EditMobSaveTests.editMobsPutInPlaceOfAnotherAreKept(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mob_copies", timeoutTicks = 1800)
    public void editMobsKilledInEveryCopyAreOneChange(GameTestHelper helper) {
        EditMobSaveTests.editMobsKilledInEveryCopyAreOneChange(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mob_next_copy", timeoutTicks = 1800)
    public void editMobsKilledAgainInAnotherCopyAreSaved(GameTestHelper helper) {
        EditMobSaveTests.editMobsKilledAgainInAnotherCopyAreSaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mobs_kept", timeoutTicks = 1800)
    public void editSavedMobsStayAfterDiscardAndReroll(GameTestHelper helper) {
        EditMobSaveTests.editSavedMobsStayAfterDiscardAndReroll(helper);
    }

    // Waits for a /reload and places the outpost twice.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mob_owner", timeoutTicks = 1800)
    public void editMobRemovalsGoToTheirOwnPiece(GameTestHelper helper) {
        EditPlaceTests.editMobRemovalsGoToTheirOwnPiece(helper);
    }

    // Reloads the server's datapacks, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mobs_saved", timeoutTicks = 2400)
    public void editSavedMobsShowAfterReload(GameTestHelper helper) {
        EditPlaceTests.editSavedMobsShowAfterReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mobs")
    public void editMobsAreFrozenAndOthersTurnedAway(GameTestHelper helper) {
        EditPlaceTests.editMobsAreFrozenAndOthersTurnedAway(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_bar", timeoutTicks = 1200)
    public void editBarShowsThePieceSeedAndUnsaved(GameTestHelper helper) {
        EditControlsTests.editBarShowsThePieceSeedAndUnsaved(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_settings", timeoutTicks = 400)
    public void editPlotsSayWhetherPackToolsAreAllowed(GameTestHelper helper) {
        EditControlsTests.editPlotsSayWhetherPackToolsAreAllowed(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_gates")
    public void editCommandsAreForPackToolsUsers(GameTestHelper helper) {
        EditControlsTests.editCommandsAreForPackToolsUsers(helper);
    }

    // Lays the structure out three times, which can take a while on a cold server.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_reroll", timeoutTicks = 2400)
    public void editRerollLaysOutWithTheSeed(GameTestHelper helper) {
        EditControlsTests.editRerollLaysOutWithTheSeed(helper);
    }

    // Reloads the server's datapacks, so it runs on its own rather than alongside other tests.
    @GameTest(template = EMPTY_STRUCTURE, batch = "vault_switch", timeoutTicks = 1200)
    public void vaultSwitchesApplyAfterReload(GameTestHelper helper) {
        EditContainerTests.vaultSwitchesApplyAfterReload(helper);
    }

    // Places the bastion again until it has its treasure room, so it gets time for many placings.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_spawners", timeoutTicks = 6000)
    public void editSpawnersShowTheBrowsersPopup(GameTestHelper helper) {
        EditContainerTests.editSpawnersShowTheBrowsersPopup(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_containers", timeoutTicks = 100)
    public void editTrialSpawnersShowTheirMobs(GameTestHelper helper) {
        EditContainerTests.editTrialSpawnersShowTheirMobs(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_containers", timeoutTicks = 1200)
    public void editLootContainersShowJesLootInstead(GameTestHelper helper) {
        EditContainerTests.editLootContainersShowJesLootInstead(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_containers_other", timeoutTicks = 1200)
    public void editOtherBlocksAreLeftToTheGame(GameTestHelper helper) {
        EditContainerTests.editOtherBlocksAreLeftToTheGame(helper);
    }

    // Lays out the bastion, which can take a while on a cold server.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_fresh", timeoutTicks = 2400)
    public void editPlotsStartWithNothingUnsaved(GameTestHelper helper) {
        EditPlaceTests.editPlotsStartWithNothingUnsaved(helper);
    }

    // Places a few structures in turn, or with -Pedit_all every one, each given up to a minute.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_all_clean", timeoutTicks = 20000000)
    public void editEveryStructureStartsClean(GameTestHelper helper) {
        EditCleanTests.editEveryStructureStartsClean(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_grid", timeoutTicks = 1200)
    public void editGridShowsEveryPiece(GameTestHelper helper) {
        EditGridTests.editGridShowsEveryPiece(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_grid_copy", timeoutTicks = 1200)
    public void editGridEditsReachAssembledCopies(GameTestHelper helper) {
        EditGridTests.editGridEditsReachAssembledCopies(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_voids", timeoutTicks = 1200)
    public void editVoidsViewIsSent(GameTestHelper helper) {
        EditVoidsTests.editVoidsViewIsSent(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_void_clicks")
    public void voidsClickThroughWhenOff(GameTestHelper helper) {
        EditVoidsTests.voidsClickThroughWhenOff(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_help")
    public void editHelpButtonsRunEditCommands(GameTestHelper helper) {
        EditControlsTests.editHelpButtonsRunEditCommands(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_disclaimer")
    public void editLoadSaysItIsAWorkInProgress(GameTestHelper helper) {
        EditControlsTests.editLoadSaysItIsAWorkInProgress(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_place_igloo", timeoutTicks = 1200)
    public void editPlotsHoldTheIglooOnItsGround(GameTestHelper helper) {
        EditPlaceTests.editPlotsHoldTheIglooOnItsGround(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_plots")
    public void sameStructureSharesAPlot(GameTestHelper helper) {
        EditTests.sameStructureSharesAPlot(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_far", timeoutTicks = 300)
    public void releasedPlotsAreEmptiedFarOut(GameTestHelper helper) {
        EditTests.releasedPlotsAreEmptiedFarOut(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_view")
    public void editViewSettingsStartAgainEachTime(GameTestHelper helper) {
        EditTests.editViewSettingsStartAgainEachTime(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_early")
    public void editCommandsWaitForTheStructure(GameTestHelper helper) {
        EditTests.editCommandsWaitForTheStructure(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_stuck")
    public void stuckPlayersAreToldOnce(GameTestHelper helper) {
        EditTests.stuckPlayersAreToldOnce(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_restart")
    public void restartsSendPlayersBack(GameTestHelper helper) {
        EditTests.restartsSendPlayersBack(helper);
    }

    // Waits 30 ticks for the server tick check, past the default timeout on 26.x.
    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_access", timeoutTicks = 100)
    public void losingAccessSendsPlayersBack(GameTestHelper helper) {
        EditTests.losingAccessSendsPlayersBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_other_way")
    public void leavingAnotherWayPutsTheGameModeBack(GameTestHelper helper) {
        EditTests.leavingAnotherWayPutsTheGameModeBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_refused")
    public void refusedMovesLoseNothing(GameTestHelper helper) {
        EditTests.refusedMovesLoseNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_void")
    public void fallingOutOfAPlotGoesBackUp(GameTestHelper helper) {
        EditTests.fallingOutOfAPlotGoesBackUp(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_unreadable")
    public void unreadableSessionFilesAreKeptAside(GameTestHelper helper) {
        EditTests.unreadableSessionFilesAreKeptAside(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_light", timeoutTicks = 300)
    public void editDimensionStaysAtMidday(GameTestHelper helper) {
        EditTests.editDimensionStaysAtMidday(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_refusals")
    public void editRefusalsChangeNothing(GameTestHelper helper) {
        EditRefusalTests.editRefusalsChangeNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_stopping_stuck")
    public void editStoppingLetsGoOfStuckPlayersPlots(GameTestHelper helper) {
        EditRefusalTests.editStoppingLetsGoOfStuckPlayersPlots(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_restore_unseen", timeoutTicks = 1200)
    public void editRestoresPlayersWhoLeftUnseen(GameTestHelper helper) {
        EditRefusalTests.editRestoresPlayersWhoLeftUnseen(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_leftover_players", timeoutTicks = 400)
    public void editChecksSendBackLeftoverPlayers(GameTestHelper helper) {
        EditRefusalTests.editChecksSendBackLeftoverPlayers(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_broken_file")
    public void editSessionFilesWithGoneHomesAndBrokenEntries(GameTestHelper helper) {
        EditRefusalTests.editSessionFilesWithGoneHomesAndBrokenEntries(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_not_placed", timeoutTicks = 400)
    public void editTellsWhenAStructureCantBePlaced(GameTestHelper helper) {
        EditRefusalTests.editTellsWhenAStructureCantBePlaced(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_plot_edges", timeoutTicks = 1800)
    public void editPlacedPlotEdges(GameTestHelper helper) {
        EditPlotEdgeTests.editPlacedPlotEdges(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_code_built", timeoutTicks = 1800)
    public void editCodeBuiltChestsComeBack(GameTestHelper helper) {
        EditPlotEdgeTests.editCodeBuiltChestsComeBack(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_grid_palettes", timeoutTicks = 1800)
    public void editGridShowsEveryPalette(GameTestHelper helper) {
        EditPlotEdgeTests.editGridShowsEveryPalette(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_mob_facing", timeoutTicks = 1800)
    public void editMobsFaceTheWayTheyStood(GameTestHelper helper) {
        EditPlotEdgeTests.editMobsFaceTheWayTheyStood(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_placing", timeoutTicks = 1800)
    public void editPlacingDoesNotReact(GameTestHelper helper) {
        EditInertTests.editPlacingDoesNotReact(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_loot", timeoutTicks = 1800)
    public void editLootChestsStayAsPlaced(GameTestHelper helper) {
        EditInertTests.editLootChestsStayAsPlaced(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_data", timeoutTicks = 1800)
    public void editBlockDataRemovesNothing(GameTestHelper helper) {
        EditInertTests.editBlockDataRemovesNothing(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_entities", timeoutTicks = 1800)
    public void editTemplateEntitiesStayAsPlaced(GameTestHelper helper) {
        EditInertTests.editTemplateEntitiesStayAsPlaced(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_unseen_mobs", timeoutTicks = 1800)
    public void editMobsPlacedUnseenCountAsPlaced(GameTestHelper helper) {
        EditInertTests.editMobsPlacedUnseenCountAsPlaced(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_cave_air", timeoutTicks = 1800)
    public void editLeftoverCaveAirIsNoChange(GameTestHelper helper) {
        EditInertTests.editLeftoverCaveAirIsNoChange(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "edit_inert_floor", timeoutTicks = 1800)
    public void editStructuresStayAboveTheFloor(GameTestHelper helper) {
        EditInertTests.editStructuresStayAboveTheFloor(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "choices_reload", timeoutTicks = 1200)
    public void madeChoicesReload(GameTestHelper helper) {
        MisfitTests.madeChoicesReload(helper);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void neverRolledItemsLeaveTheirKinds(GameTestHelper helper) {
        LootIntegrationsTests.neverRolledItemsLeaveTheirKinds(helper);
    }
}
