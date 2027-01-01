# Changelog

## [Unreleased]

### Added
- Edit a structure's files in the game (experimental, you may run into bugs): press Edit files in Pack tools to change its biomes, how often it generates, its pieces and its processors, as a form, as text or on a map

## [1.4.2] - 2027-01-01

### Added
- Minecraft 1.21.11 on Fabric, Forge and NeoForge, with JEI and REI

### Changed
- Edit plots no longer change a structure by themselves, such as its chests, rails and redstone
- A shorter message when you enter the edit dimension
- Loot that almost never comes up (0.1% or less) is no longer listed

### Fixed
- Many structures that never showed a preview now do, such as kobold dens
- Crash after previews failed to draw on 26.2 and newer
- Crash on start with newer NeoForge 26.4
- Crash when opening Found in structures in REI on 26.1.2 and newer
- Esc going back and forth between REI and a structure
- The chest button not working on REI's recipe screen on 26.1.2 and newer
- Clicking inside a loot editor field no longer undoes what you were typing

## [1.4.1] - 2026-12-19

### Fixed
- The chest button now shows on EMI's, JEI's and REI's recipe screens too

## [1.4.0] - 2026-12-19

### Added
- Edit structures in the world (experimental, you may run into bugs): pick Edit in world in Pack tools, or type /jes edit load, to change a structure's blocks, chests, spawners and mobs in a separate creative dimension. Its pieces are laid out in a grid beside it, an edit to one piece shows on every copy of it, and structure voids are shown. Saved changes show up in newly generated copies after /reload
- A chest button beside EMI's, JEI's or REI's buttons opens the structure browser. You can hide it in the settings
- A dropdown menu beside the Pack tools button opens the structure you're looking at in any Pack tools tab that can change it
- A Pack tools switch to hold EMI reloads while you make changes
- Simplified Chinese translation, thanks to GreatFood404
- Players without JES can join a server that has it
- Review an edit before saving it
- When a mod update changes something you edited, Pack tools shows both sides so you can keep yours or use the mod's
- Found in shows early results as soon as you join, marked with an i, and fills in the full list a few minutes later

### Changed
- A new mod icon
- Updating a modpack only rescans the structures that changed, so loot chances are ready much sooner
- EMI loads once on a new world's first start, instead of twice
- Pack tools has a new look
- The Server rules tab is gone, use the config file on dedicated servers
- A settings file with a mistake is left as it is: JES uses its defaults and the log says what to fix
- The fly button is now called Free camera, with a new icon
- Found in leaves out loot a chest gives 0.1% of the time or less

### Fixed
- Structures that only generate where two biomes meet, like Integrated Villages' pirate village, now show a preview
- Chests list every kind of potion and enchanted book they can give
- Loot chances now update when a modpack changes nested loot tables or tags
- Trial chambers show all their spawner rooms in packs with Lithostitched
- Lots of small fixes to loot chances and Pack tools

### Screenshots
![Editing Towns and Towers' Birch Forest Pillager Outpost in the edit dimension](https://i.moogsmods.com/images/67531cb6f16c4304be2a8991f7ee49db.png)
![A village's pieces laid out in a grid and connected in the edit dimension](https://i.moogsmods.com/images/641f60718edc4e6c930ed9367e44888d.png)
![Placing blocks in an edit plot, with the unsaved count at the top](https://i.moogsmods.com/images/178760a074a54709bfe67eb07d7fa61b.png)
![Reviewing your changes before saving them](https://i.moogsmods.com/images/973496b715c74d1181de2e3c6f7a046a.png)
![The saved change in a newly generated copy of the outpost](https://i.moogsmods.com/images/96c75bbd4cd14ea9a6ad368269e98756.png)
![Your changes: every change listed by piece, with Keep or Discard, and the preview tinted to match](https://i.moogsmods.com/images/fb0b9f35386f434e90a3ff76fbe457ee.png)
![The block tour turns the preview to each changed block](https://i.moogsmods.com/images/f3970433595348578a6bacbe4d0afab7.png)
![After a mod update, pick yours or the mod's for each change that no longer fits](https://i.moogsmods.com/images/87d4e80cc51e43578c48f3c1f9f390ca.png)
![Pack tools' Your edits tab: what needs a look and what you changed recently, grouped by mod](https://i.moogsmods.com/images/93b630ba506b418eb6fdc4cc226f740c.png)
![Search finds unedited loot tables too, with your edited ones first](https://i.moogsmods.com/images/48d58f4dfea74fe18fed216c16d7a3a4.png)
![The dropdown beside Pack tools opens the current structure in a Pack tools tab](https://i.moogsmods.com/images/98e8d485289e4df78ea6d2d85126d2fe.png)
![The Free camera button and its new icon](https://i.moogsmods.com/images/131d46b00f744bdea72654443e396874.png)
![The chest button beside EMI's search bar opens the structure browser](https://i.moogsmods.com/images/1fd36095459544519419f09fef8105b1.png)
![The Hold EMI reloads switch in Pack tools](https://i.moogsmods.com/images/e5aaefcb3fa94dd4841dacaba507d6f6.png)

## [1.3.1] - 2026-12-09

### Added
- Supports Minecraft 26.4 on Fabric and NeoForge

## [1.3.0] - 2026-11-27

### Added
- A settings button beside a structure's mod name opens that mod's settings, in single player
  ![The settings button beside a mod name](https://i.moogsmods.com/images/be9d9857624f4367ba1a422f7be36306.png)
  - When another mod turns a structure off or replaces it, the Info tab links to that mod's settings
    ![The Info tab linking to a mod's settings](https://i.moogsmods.com/images/bb9bcb39a5cf4c2bb31fbf84517cec88.png)
- A Command only setting: the browser opens only with /jes open, and nothing is added to recipe viewers or other mods' screens; Pack tools changes still apply
- A fly button in the preview: fly through a structure with your movement keys and the mouse, like spectator mode, and click chests and spawners to open them
  ![Flying through a structure](https://i.moogsmods.com/images/f90e35677b9c4e6dbf7eef88e54cf64b.png)
- /jes reload rebuilds the loot chances and structure previews from scratch and reloads the settings and names; /jes reload loot does only the loot chances. Pack tools users and the server console can use them

### Fixed
- In packs with Tierify, such as Prominence II, loot chances show many times faster and the full loot list is ready much sooner
- Pictures in the structure list are drawn again after a GUI scale or resource pack change, instead of staying blurry or out of date until you rejoin
- Looking up a potion, a tipped arrow, or a book a chest names (like Swift Sneak) in EMI, JEI or REI now finds the structures that give it
  ![Structures that give a potion, shown in EMI](https://i.moogsmods.com/images/f1c42766c82f400eab4cfc16e11d83fc.png)
- In the loot editor, turning an entry into an alternatives, group or sequence keeps its conditions
- Items that Item Obliterator removes no longer show in loot chances, rolled chests or Found in
- Quitting or reloading while the loot list is still being built no longer starts it over: it carries on from where it stopped
- Hovering a row in the Blocks tab no longer makes the preview stutter on big structures
- The loot editor no longer offers functions on alternatives, groups and sequences before Minecraft 26.3, as the game ignores them there
- Closing the browser no longer keeps the last structure it showed in memory
- Very rare items in the combined chances now read <0.1% too, instead of 0.0%
- The small Nether ruins from Moog's Nether Structures now show a preview
- Loot chances now update after a Pack tools edit and /reload, or after reopening the world, in packs where they kept showing the old chances until the game was restarted

### Changed
- Chances for chest loot no mod changes as it's rolled are now exact, worked out from the loot table, and shown at once
- Loot chances and Found in lists are ready sooner in big packs, on every loader, as chests no mod changes are no longer rolled in full
- On a first start or after your mods change, Found in and item search show most of the loot soon after you join, and the rest fills in as it's found
- EMI, JEI and REI show Just Enough Structures' loot as soon as you join, instead of waiting for the full list
- Items other mods add to chests through loot modifiers are listed straight away, before any chances are rolled
- Rare items NeoForge mods add to chests are now listed with their exact chances
- Loot chances are kept between game starts, so they show at once after the first start until the pack's mods or loot change
- The game's log now says why when loot can't all be listed, or the browser's settings or notes can't be read or saved
- Loot chances for potions, tipped arrows, enchanted books and enchanted gear now show every kind they come in: the picture cycles through them and the tooltip gives each one's chance
  ![The tooltip listing every enchanted book kind and its chance](https://i.moogsmods.com/images/fef311dfd2054d849189bee535102aa0.png)
- On servers that let everyone find structures, players below operator level wait 10 seconds between finds, so it can't be used to slow the server down
- In packs with Loot Integrations, such as Prominence II, Found in now lists everything it can add to a chest, the same every time, and the full loot list is ready sooner
- The preview only spins until you move the camera, and spins again after Reset view or when you open another structure

### Coming soon
- Just Enough Structures will be optional for players: you'll be able to join a server that has it without installing it yourself. Pack tool changes will be applied

## [1.2.0] - 2026-11-05

### Added
- FTB Quests: clicking a Find Structure task opens that structure in Just Enough Structures, and the task's tooltip says so
- Search by structure tag with #, like #minecraft:village. A Find Structure task for a tag opens the browser on that search

### Fixed
- EMI now loads once when you join a world, instead of loading again a few seconds later
  - The exception is the first game after your mods or datapacks change, such as after an update: Just Enough Structures then looks through every structure again, and EMI loads once more when it has finished, to add the full loot lists
- Clicking the top edge of a row in the structure list no longer picks the row above or folds the mod's heading
- A mod's loot table that fails now and then no longer shows chances from only a few rolls, or "Never gives anything"
- JEI no longer pauses and uses more memory each time JES's loot list is sent again, for example after /reload
- The loot list is ready a few seconds sooner after joining a world, as some mods' chests are no longer rolled again every time

## [1.1.0] - 2026-10-27

### Added
- Found in now lists items structures place in the world, like the End city's elytra
- Found in now lists items other mods add to structure chests
- JEI, EMI and REI show the Found in tab straight away, with its progress, while structures are still being scanned
- A setting to choose whether JEI, EMI and REI show JES's Found in tab, other mods' chest loot tabs, or both
- Clicking a loot table's name in EMI Loot opens the structures that use it

### Fixed
- Loot chances are now more accurate
- Markers outside the preview no longer take clicks from the structure list, Reroll or the layer slider
- Found in no longer lists Book where chests only have enchanted books
- Treasure maps now show their real chance in Found in, the Loot tab and chest previews
- Very rare loot reads <0.1% instead of 0.0%, including the chance of finding at least one
- Keeping a structure's loot secret or hiding a structure in Pack tools now applies straight away, without /reload
- The chances tooltip no longer says things like "shulker boxs"
- /jes open now tells players without the mod, or with a different version, what to install
- Tabs, links and other controls in the browser, its popups and Pack tools now click like buttons and are read by the narrator
- Saving the settings screen while in a world no longer makes Pack tools forget the changes waiting for a /reload
- A comma after the last entry in a settings file no longer makes the whole file be ignored, which on servers showed hidden structures again
- A typo in the server settings no longer undoes them on /reload: the settings already in use are kept until it's fixed
- Chances and chest previews are now the same for every player, whichever dimension the first one to look was in
- Chances and other numbers now look the same on computers set to other languages
- EMI no longer shows a delay warning for JES while the loot list is on its way
- NeoForge no longer warns about JES's logo when the game starts

### Changed
- Clearer wording in the browser, Pack tools and the loot editor, and permission levels read the same on both settings screens

## [1.0.0] - 2026-10-22

First public release.

- Press K to browse every structure from vanilla, mods and datapacks, built by their own mod's code
- Turn, zoom and slice the 3D preview, or make it fill the screen
- See each structure's loot, with every item's chance from thousands of real rolls
- Search for an item to find the structures that can give it
- See a structure's mobs and spawners, where it spawns, and a block list you can copy
- With cheats on, find the nearest one and teleport there
- Star favourites and write your own notes on any structure
- Works with JEI, EMI, REI, Explorer's Compass, Mod Menu and resource packs
- Pack tools for modpack makers and server owners: edit loot tables, change chest loot and spawner mobs, hide or rename structures, and set who can do what
- Runs on Minecraft 1.20.1 with Fabric or Forge, and 1.21.1, 26.1.2, 26.2 and 26.3 with Fabric, NeoForge or Forge
- Required on the client and server
