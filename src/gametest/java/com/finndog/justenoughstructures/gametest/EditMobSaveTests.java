package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.check;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.gametest.EditDataTests.Plot;
import com.finndog.justenoughstructures.gametest.EditDataTests.Target;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.client.screen.ChangeRows;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.monster.zombie.Zombie;
*///?} else {
import net.minecraft.world.entity.monster.Zombie;
//?}
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Saving a structure's mobs from an edit plot: one that replaces a mob of the template is kept, a mob
 * taken out of several copies of its piece is taken out once, and saved changes show in the plot before
 * the next /reload. The template's mob is one the tests give it, a zombie called Own.
 */
public final class EditMobSaveTests {
    private static final ResourceLocation ZOMBIE = Ids.parse("zombie");

    private EditMobSaveTests() {
    }

    /**
     * The template's zombie killed and saved, then another put where it stood and saved, leaves the new
     * one; so does killing that one and putting a third there in one save.
     */
    public static void editMobsPutInPlaceOfAnotherAreKept(GameTestHelper helper) {
        Target[] spot = {null};
        play(helper, spot, List.of(
                plot -> {
                    zombies(plot, spot[0], "Own").get(0).discard();
                    plot.save(1, "the killed zombie");
                    check(afterReload(spot[0]).isEmpty(), "with its zombie killed, the template still gets " + afterReload(spot[0]));
                    add(plot, spot[0], "New");
                    plot.save(1, "another zombie in its place");
                    check(afterReload(spot[0]).equals(List.of("New")), "with another zombie in its place, the template gets " + afterReload(spot[0]));
                    zombies(plot, spot[0], "New").get(0).discard();
                    add(plot, spot[0], "Newer");
                    plot.save(2, "a third in place of that one");
                    check(afterReload(spot[0]).equals(List.of("Newer")), "with a third zombie in place of that one, the template gets " + afterReload(spot[0]));
                    return true;
                }));
    }

    /**
     * The template's zombie killed in every copy of its piece, or in one after another with a save
     * between, is one change, and doesn't take out the zombie put in its place.
     */
    public static void editMobsKilledInEveryCopyAreOneChange(GameTestHelper helper) {
        Target[] spot = {null};
        play(helper, spot, List.of(
                plot -> {
                    zombies(plot, spot[0], "Own").forEach(Zombie::discard);
                    add(plot, spot[0], "New");
                    check(plot.unsaved() == 2, "a zombie killed in every copy and one added count as " + plot.unsaved() + " unsaved, not 2");
                    plot.save(2, "a zombie killed in every copy and one added");
                    check(changes(spot[0]) == 2, "the save wrote " + changes(spot[0]) + " changes, not 2");
                    check(afterReload(spot[0]).equals(List.of("New")), "the template gets " + afterReload(spot[0]));
                    return true;
                },
                plot -> {
                    // A file with one removal too many, as JES saved them before: the first save here takes New back out, the second writes both.
                    MobPatches.save(spot[0].template(), List.of(new MobPatches.Edit(ZOMBIE, at(spot[0]), named("New"), false)));
                    MobPatches.save(spot[0].template(), List.of(new MobPatches.Edit(ZOMBIE, at(spot[0]), null, false), new MobPatches.Edit(ZOMBIE, at(spot[0]), named("New"), true)));
                    check(changes(spot[0]) == 3, "the file has " + changes(spot[0]) + " changes, not two removals and one zombie");
                    check(afterReload(spot[0]).equals(List.of("New")), "with a spare removal in the file, the template gets " + afterReload(spot[0]));
                    return true;
                }));
    }

    /**
     * The list of changes shows mobs as well as blocks: the template's zombie killed in every copy of its
     * piece is listed once as taken out, and a zombie added is listed as added with its data, both under
     * their piece, each counted in what a save keeps. After the save neither is listed.
     */
    public static void editMobChangesAreListed(GameTestHelper helper) {
        Target[] spot = {null};
        play(helper, spot, List.of(
                plot -> {
                    check(EditSessions.mobChanges(plot.player()).isEmpty(), "the plot as placed lists mobs: " + EditSessions.mobChanges(plot.player()));
                    zombies(plot, spot[0], "Own").forEach(Zombie::discard);
                    add(plot, spot[0], "New");
                    List<PlacedStructure.ListedMob> listed = EditSessions.mobChanges(plot.player());
                    check(listed.size() == 2, "a zombie killed in every copy and one added are listed as " + listed);
                    PlacedStructure.ListedMob gone = listed.stream().filter(mob -> !mob.added()).findFirst().orElseThrow(
                            () -> new IllegalStateException("the zombie killed isn't listed: " + listed));
                    PlacedStructure.ListedMob added = listed.stream().filter(PlacedStructure.ListedMob::added).findFirst().orElseThrow(
                            () -> new IllegalStateException("the zombie added isn't listed: " + listed));
                    for (PlacedStructure.ListedMob mob : listed) {
                        check(mob.template().equals(spot[0].template()) && mob.type().equals(ZOMBIE) && mob.local().distanceTo(at(spot[0])) <= MobPatches.NEAR,
                                "a zombie is listed in " + mob.template() + " at " + mob.local() + ", not in " + spot[0].template() + " at " + at(spot[0]));
                    }
                    check(gone.data() == null, "the template's own zombie is listed with data " + gone.data());
                    check(added.data() != null && added.data().toString().contains("New"), "the zombie added is listed with data " + added.data());
                    List<ChangeRows.Group> groups = ChangeRows.groups(EditSessions.changes(plot.player()), listed);
                    check(groups.size() == 1 && groups.get(0).template().equals(spot[0].template()) && groups.get(0).mobs().size() == 2
                                    && groups.get(0).mobs().get(0).added() && !groups.get(0).mobs().get(1).added(),
                            "the mobs are shown in the groups " + groups);
                    check(ChangeRows.keptInGroups(groups) == 2, "the list says a save keeps " + ChangeRows.keptInGroups(groups) + " changes, not 2");
                    plot.save(2, "a zombie killed in every copy and one added");
                    check(EditSessions.mobChanges(plot.player()).isEmpty(), "after the save, the list holds " + EditSessions.mobChanges(plot.player()));
                    return true;
                }));
    }

    /**
     * With a zombie added where the template has its own, killing the template's takes out that one and
     * not the added one, also once they're placed again; and with two added there, killing one keeps the other.
     */
    public static void editMobsStandingTogetherAreToldApart(GameTestHelper helper) {
        Target[] spot = {null};
        play(helper, spot, List.of(
                plot -> {
                    add(plot, spot[0], "New");
                    plot.save(1, "a zombie beside the template's");
                    zombies(plot, spot[0], "Own").get(0).discard();
                    plot.save(1, "the template's own killed");
                    check(afterReload(spot[0]).equals(List.of("New")), "with its own killed beside an added one, the template gets " + afterReload(spot[0]));
                    add(plot, spot[0], "Newer");
                    plot.save(1, "a second added zombie");
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    shows(plot, spot[0], "with two added zombies", 0, 1);
                    zombies(plot, spot[0], "Newer").get(0).discard();
                    plot.save(1, "the second added zombie killed");
                    check(afterReload(spot[0]).equals(List.of("New")), "with the second added zombie killed, the template gets " + afterReload(spot[0]));
                    add(plot, spot[0], "Newer");
                    plot.save(1, "a second added zombie again");
                    zombies(plot, spot[0], "Newer").stream().filter(zombie -> zombie.distanceToSqr(Vec3.atBottomCenterOf(plot.first(spot[0]))) < 1).forEach(Zombie::discard);
                    plot.save(1, "the second added zombie killed again");
                    check(afterReload(spot[0]).equals(List.of("New")), "with the second added zombie killed again, the template gets " + afterReload(spot[0]));
                    return true;
                }));
    }

    /** The template's zombie killed in one copy and saved, then in the next: that's the same change, so nothing is left to save. */
    public static void editMobsKilledAgainInAnotherCopyAreSaved(GameTestHelper helper) {
        Target[] spot = {null};
        play(helper, spot, List.of(
                plot -> {
                    zombies(plot, spot[0], "Own").get(0).discard();
                    plot.save(1, "the zombie killed in one copy");
                    zombies(plot, spot[0], "Own").get(0).discard();
                    check(plot.unsaved() == 0, "the same zombie killed in another copy counts as " + plot.unsaved() + " unsaved");
                    plot.save(0, "the same zombie killed in another copy");
                    check(changes(spot[0]) == 1, "the saves wrote " + changes(spot[0]) + " changes, not 1");
                    return true;
                }));
    }

    /**
     * Saved mob changes show in every copy placed again before the next /reload, after a discard and a
     * reroll, with nothing counted as unsaved: a killed zombie is gone, an added one is there once, and
     * one added and taken out again is gone too, also when the template was loaded with it in between.
     */
    public static void editSavedMobsStayAfterDiscardAndReroll(GameTestHelper helper) {
        Target[] spot = {null};
        play(helper, spot, List.of(
                plot -> {
                    zombies(plot, spot[0], "Own").get(0).discard();
                    add(plot, spot[0], "New");
                    plot.save(2, "a zombie in place of the template's");
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    shows(plot, spot[0], "after a discard", 0, 1);
                    EditSessions.Result rerolled = EditSessions.reroll(plot.player(), EditSessions.seed(EditDataTests.OUTPOST));
                    check(rerolled.done(), "rerolling was refused: " + rerolled.message().getString());
                    return true;
                },
                plot -> {
                    shows(plot, spot[0], "after a reroll", 0, 1);
                    zombies(plot, spot[0], "New").get(0).discard();
                    plot.save(1, "the added zombie taken out again");
                    check(changes(spot[0]) == 1 && afterReload(spot[0]).isEmpty(), "the added zombie taken out again leaves " + changes(spot[0])
                            + " changes, and the template gets " + afterReload(spot[0]));
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    shows(plot, spot[0], "after taking the added zombie out again", 0, 0);
                    add(plot, spot[0], "New");
                    plot.save(1, "another zombie added");
                    // As the next /reload does.
                    MobPatches.apply(spot[0].template(), plot.server().getStructureManager().get(spot[0].template()).orElseThrow());
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    shows(plot, spot[0], "with the added zombie loaded", 0, 1);
                    zombies(plot, spot[0], "New").get(0).discard();
                    plot.save(1, "the loaded zombie taken out again");
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    shows(plot, spot[0], "after taking the loaded zombie out again", 0, 0);
                    return true;
                }));
    }

    /** Plays {@code steps} once an outpost template shown in several copies has a zombie of its own, and puts the template away after. */
    private static void play(GameTestHelper helper, Target[] spot, List<Predicate<Plot>> steps) {
        MinecraftServer server = helper.getLevel().getServer();
        List<Predicate<Plot>> all = new ArrayList<>();
        all.add(plot -> {
            // An empty spot that's in no other piece's box, so a zombie added there goes to this template.
            spot[0] = EditDataTests.copied(plot, owned -> owned.expected().isAir()).stream().filter(target -> plot.copies(target).stream()
                    .allMatch(copy -> plot.placed().pieceAt(copy).template().id().equals(target.template()))).findFirst().orElseThrow();
            StructureTemplate template = server.getStructureManager().get(spot[0].template()).orElseThrow();
            entities(template).add(own(spot[0]));
            check(EditSessions.discard(plot.player()).done(), "discarding was refused");
            return true;
        });
        all.add(plot -> {
            shows(plot, spot[0], "with the template's own zombie", 1, 0);
            return true;
        });
        all.addAll(steps);
        EditDataTests.play(helper, all, () -> {
            if (spot[0] != null) {
                ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(spot[0].template());
            }
        });
    }

    /** Checks how many zombies of each kind every copy of the piece has, and that nothing is unsaved. */
    private static void shows(Plot plot, Target spot, String when, int own, int added) {
        int copies = (int) plot.placed().pieces().stream().filter(piece -> piece.template().id().equals(spot.template())).count();
        check(copies > 1, "the plot has " + copies + " copies of " + spot.template());
        check(zombies(plot, spot, "Own").size() == own * copies && zombies(plot, spot, "New").size() == added * copies, when + ", " + copies + " copies of "
                + spot.template() + " have " + zombies(plot, spot, "Own").size() + " of its own zombies and " + zombies(plot, spot, "New").size() + " added ones");
        check(plot.unsaved() == 0, when + ", " + plot.unsaved() + " changes count as unsaved");
    }

    private static List<Zombie> zombies(Plot plot, Target spot, String name) {
        return plot.level().getEntitiesOfClass(Zombie.class, AABB.of(plot.placed().area()), zombie -> zombie.isAlive() && name.equals(zombie.getName().getString()));
    }

    /** Puts a zombie where the template's own stands, in the first copy of its piece. */
    private static void add(Plot plot, Target spot, String name) {
        BlockPos world = plot.first(spot);
        Zombie zombie = new Zombie(plot.level());
        zombie.setPos(world.getX() + 0.5, world.getY(), world.getZ() + 0.5);
        zombie.setCustomName(Component.literal(name));
        plot.level().addFreshEntity(zombie);
    }

    private static Vec3 at(Target spot) {
        return new Vec3(spot.local().getX() + 0.5, spot.local().getY(), spot.local().getZ() + 0.5);
    }

    private static CompoundTag named(String name) {
        CompoundTag nbt = new CompoundTag();
        //? if >=1.21.5 {
        /*nbt.putString("CustomName", name);
        *///?} else {
        nbt.putString("CustomName", "\"" + name + "\"");
        //?}
        return nbt;
    }

    private static StructureTemplate.StructureEntityInfo own(Target spot) {
        CompoundTag nbt = named("Own");
        nbt.putString("id", ZOMBIE.toString());
        return new StructureTemplate.StructureEntityInfo(at(spot), spot.local(), nbt);
    }

    /** The names of the zombies the template's mobs.json changes leave, given it has only its own. */
    private static List<String> afterReload(Target spot) {
        StructureTemplate template = StructureTemplateAccessor.justenoughstructures$create();
        entities(template).add(own(spot));
        MobPatches.apply(spot.template(), template);
        // A name is a text component, written as JSON before 1.21.5.
        return entities(template).stream().map(info -> Nbt.string(info.nbt, "CustomName").replaceAll("\\{\"text\":|[\"}]", "")).toList();
    }

    private static long changes(Target spot) {
        return MobPatches.all().stream().filter(patch -> patch.template().equals(spot.template())).count();
    }

    private static List<StructureTemplate.StructureEntityInfo> entities(StructureTemplate template) {
        return ((StructureTemplateAccessor) template).justenoughstructures$entities();
    }
}
