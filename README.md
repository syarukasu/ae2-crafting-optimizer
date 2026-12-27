# AE2 Crafting Optimizer (ACO)

[日本語](README_ja.md) · [Releases](https://github.com/syarukasu/ae2-crafting-optimizer/releases)

ACO improves autocrafting and storage updates for Applied Energistics 2 on Minecraft 1.20.1 Forge. Version 3.0.0 introduces a unified crafting engine that keeps large orders, available stock, and expected outputs in exact `BigInteger` quantities.

## What's new in 3.0.0

- **Crafting execution.** Compatible processing patterns can reserve inputs, extract materials, and deliver batches without expanding the order one execution at a time. Tasks waiting for inputs resume when the relevant stock changes. The engine uses the original coprocessor settings.
- **Large orders.** The crafting amount and confirmation screens support expressions such as `10^21` and `1e21`. Orders up to `10^1024` retain the exact quantity over the wire. Orders above the standard AE2 input range require ACO on both client and server.
- **Storage.** The network ledger applies changed-key entries from compatible cells and tracked subnets. Mounts without a supported journal use their existing listing path. The fuzzy bound for an immutable `AEItemKey` is reused.
- **Return to crafting CPUs.** The waiting-key index can skip empty CPU searches and dispatch directly to tracked CPUs when their waiting state is known. The standard path remains available for untracked CPUs, incompatible mixins, and pending overload claims.
- **Pattern lookup.** AE2's `getCraftingFor` sorts the patterns of an output by priority only after a provider is added, removed or updated, as upstream AE2 #9000 does. The returned order, elements, unmodifiable list and empty-key result are unchanged. It switches off on AE2 builds whose class shape differs. `CraftingSortOnceMixin=false` (or `craftingSortOnce=false`) turns it off.
- **Mekanism factories with raised stack sizes.** With a mod such as Bigger Stacks, a factory's auto-sort could lose items. ACO sorts instead, keeping every item, only when a slot holds more than its item's stack size or the slots hold more than about 2.1 billion items in all (`MekFactorySortMixin`). `compat.mekanism.factorySort=false` turns it off. The number of processes does not matter: factories of add-ons with 256 are sorted too.
- **Slots of more than an int.** With [Bigger Stacks Long](https://github.com/syarukasu/biggerstacks-long), a pattern provider's bulk push reads how much a slot really holds, up to 9,223,372,036,854,775,807, and gives each item of a craft slots of its own. A slot that mod does not answer for is counted as before.
- **GTCEu's ME pattern buffer.** It takes every craft it is pushed, without a limit, so AE2's push per craft could go on for minutes within one tick with a large order on a CPU of many co-processors, until the server was stopped. ACO hands over all crafts in one push of the buffer's own, with the same result. Buffers of add-ons that extend it (GTMUtils, GT Extra) are served too, unless their own push does more than hand on. `compat.gtceu.bufferBatch=false` turns it off. Pattern providers of add-ons that only read their patterns anew before listing them (InsaneAE) now take whole batches as AE2's own do.
- **Crafts larger than one tank of a GTCEu machine.** GTCEu puts a fluid into one input tank alone, so AE2 fills that tank, keeps the rest in the pattern provider, and the machine never starts. Where one craft takes more of a fluid than a tank holds, but not more than all of the machine's or hatch's input tanks, a pattern provider now spreads it over several of them: whole, or not yet while they have no room. Crafts that fit a tank are pushed as before. Machines with a cover on that face, and AdvancedAE's providers, are left as they are. `compat.gtceu.splitTanks=false` turns it off.
- **Recipes that go both ways.** Among recipes that make two items of each other (ingots and blocks, a gas and its liquid), an order AE2 could make was reported as missing ingredients when it needed the recipe ACO had set aside. ACO now goes round such recipes the way the order needs. Networks where going round makes more than it takes can still differ from AE2.
- **Tools that wear out.** A saw or a hammer that a craft gives back worn was planned as used up by every craft, so an order made far more tools than it needed or was reported as missing them. ACO now plans as many crafts as each tool lasts, as AE2 does, counting worn ones in stock and sharing a tool between recipes. A large order so waits for its few tools to come back, as in AE2.
- **Orders whose stock changes before they start.** When the network no longer holds all a plan takes, the same order is planned again on what is left as it starts. A plan that took more than half a second would hold the server up, so when it is started from the confirm screen the items still there are set aside for it, the planning runs beside the game, and the order starts by itself with those items. An order for more than 2,147,483,647 from the confirm screen is handled the same way however long its plan took. If it can no longer be made, or the screen is closed or left, everything goes back to the network; what the network has no room for, or was set aside when the server stopped, is listed by `/aco returns` and goes back by itself.

## Finding out why a craft is stuck

`/aco stuck <pos>` lists the steps held up in the crafts ACO runs on that network, and `/aco stuck <pos> <job id>` shows one craft in detail. It needs permission level 2. Each line gives the reason (no provider, machine full, waiting for outputs and so on), the item, how many are left, and where the provider and machine stand. Clicking the coordinates puts a teleport command in the chat box. Add-ons read the same through `diagnoseGrid`, `diagnoseCpu` and `diagnoseJob` of `AcoV5.api()`.

## Add-on integration

API v5 provides four optional contracts for cluster capacity, output ledgers, batch delivery, and planner policies. Contract 3 (`AcoBatchTargetSpi`) separates eligibility, capacity, preparation, and commit. A cached target that becomes ineligible after a provider setting change is rediscovered so the normal provider path can resume.

- [Advanced Quantum Engineering](https://github.com/syarukasu/advanced-quantum-engineering) 3.0.0 integrates API v5 capacity accounting and registers its three single-block quantum cores.
- InsaneAE 1.1.4 **with the ACO v5 integration patch** can register its processing provider for Contract 3. The stock 1.1.4 version alone does not imply registration.
- [AE2 Patterns](https://github.com/syarukasu/ae2-patterns) registers how a composite pattern is spread for Contract 4. Normal orders (terminals, requesters) follow its fixed (STRICT) shares too; the composite pattern itself is never counted as a craftable recipe.
- [AE2 Machines](https://github.com/syarukasu/ae2-machines) registers the machines of its factory cells for Contract 3. Providers outside a cell take whole batches with AE2 Machines installed.
- ExtendedAE Plus Infinity cells and compatible tracked storage can contribute inventory changes to the ledger. ExtendedAE Plus 1.5.1 to 1.5.3 (each cell holds its rows, `InfinityEarlyCellTrackingMixin`), 1.5.4 to 1.6.2 (one `BigInteger` map) and 1.6.3 or later (rows split into `longAmounts` and `bigAmounts`) are all served: `InfinityCellTrackingMixin` with `InfinityStorageManagerGenMixin` for the second, `InfinitySplitCellTrackingMixin` with `InfinitySplitStorageManagerGenMixin` for the third. At startup the classes' shape selects them; on any other build none applies, the cells keep ExtendedAE Plus's own listing, and the game starts normally. Turning one mixin of a pair off turns off both; `extendedae_plus=false` turns off all of them.
- AdvancedAE providers take the copies of a directional processing pattern that surely fit in one call: each target in its round robin turn, each input into the face its pattern names. The amounts per face, the send list, the send side and direction map, the round robin index and the lock match one `pushPattern` call per copy. Inside an inventory that several faces share, the slot order may differ. The copies after the batch use the provider's own push. If faces sharing one inventory take less than estimated, the rest is queued as the provider queues a remainder. When the first copy into a target shows keys of different types taking room from one another (one budget or slots any key may take), the rest goes one copy at a time, as the provider's own push does. `AdvDirectionalBatchMixin=false` (or `advanced_ae=false`) turns it off.
- The AdvancedAE quantum computer hooks (eleven mixins, three of them accessors) are checked against the classes' shape at startup and applied all together only when every member matches. On a build whose shape differs none is applied, and the quantum computer starts with AdvancedAE's own crafting. `advanced_ae=false` turns them off as well.
- ExtendedAE assembler matrices take a slow-lane batch of a crafting pattern in one call. Each copy lands on the crafter and thread that one `pushPattern` call per copy would choose, and the matrix's threads, speed, power, outputs and container items are unchanged. Before ExtendedAE 1.4.17 this uses `MatrixBatchMixin`, `MatrixClusterMixin`, `MatrixCrafterMixin` and `MatrixThreadMixin`, which switch off together. From 1.4.17 it uses `MatrixNativeBatchMixin`. Substitutes, container items and inputs other than the pattern's own keys keep the per-copy push.

### Beside other mods' mixins

ACO decides whether a fast path may run from what the applied mixins change, method by method, never from an add-on's version or its mixins' names.

- **CPU logic.** Where another mod hooks AE2's or AdvancedAE's CPU logic, AE2's own code starts and ends every craft, so all of that mod's hooks run. The unified engine executes the craft, and the CPU still shows its job and tasks as AE2 keeps them. This includes crafts started from a mod's own kind of plan, such as one started with items missing that a player brings later, crafts served by NeoECOAE's providers, which take the same whole batches as from NeoECOAE's own loop, and orders and plans that use AE2 Utility's NBT card. Only crafts served by a provider of an unknown mod that drives the push loop itself stay on the CPU logic.
- **Pattern providers.** The `pushPattern` hooks of ExtendedAE Plus, Modern AE2 Additions, Programmed Circuit Card, Expanded AE, NeoECOAE and AE2 Utility were read: the first and last copy of a batch go through the provider's own `pushPattern`, the copies between go in one call. With any other hook every copy is pushed one by one.
- **Combined patterns.** A pattern another mod made of several crafts of an encoded one makes exactly what was left of it after a reload.

## Installation

Use Minecraft **1.20.1**, **Forge 47.4.18 or later**, **Java 17 or later**, and **AE2 Forge 15.4.10 or later within the 1.20.1 line**. AE2 15.4.10 was used for the build checks. Install `aco3.0.16_1.20.1.jar` from Releases in `mods/`. Use matching ACO jars on the server and client for the large-order screen.

## Verification and limits

In one isolated Forge-pack run, a new 1,000-unit QIO Drive Supermassive order reduced its pending pattern executions by **1,413,428 over 1,230 game ticks**, compared with **584,514 over 1,217 ticks** on the prior build. The Spark window attributed **11.29 ms/tick** to the measured AE2/ACO paths, down from **13.20 ms/tick**. Both runs still had 1,000 final units outstanding at the checkpoint.

**Outputs an order can use:** AE2 lists a pattern under its first output alone. ACO also orders and plans the items, fluids and chemicals a pattern makes besides it: after the patterns that make them first, and never what a pattern only gives back of what it takes (a mold, a catalyst). `craftingByproducts=false` turns it off.

**Crafting storage:** a plan needs what AE2 counts for it (the amounts asked, the crafts, the containers left, and 8 bytes per node of the crafting tree). Only a tree of more than about a million nodes, or deeper than 256 levels, is counted by key instead.

**Intentional difference from AE2:** when a crafting CPU is broken, AE2 drops what it can as items and discards the rest (fluids, items past its drop limit, amounts beyond a long); ACO keeps that rest in its return store and puts it back into the network later instead of losing it.

The tested pack logged four existing third-party mixin application failures. Thunderbolt 2.0.0-beta.2 also lacks the legacy overload probe class in this setup, so ACO left `insertIntoCpus` on the normal route where that probe could not link. These measurements describe the tested pack and workload.

## Build

```sh
./gradlew clean check build
```

On Windows use `gradlew.bat`. The checks include Checkstyle, PMD, SpotBugs, Mixin target verification, and standalone fixtures. Place the matching ExtendedAE Plus JAR in `libs/` for the pack-specific target checks (only the pair its shape selects is checked against it); an ExtendedAE JAR placed there (`ExtendedAE*.jar`) also has its matrix batch fingerprints checked. The distributable is `build/distributions/3.0.16/aco3.0.16_1.20.1.jar`.

ACO is licensed under [LGPL-3.0-only](LICENSE). See [NOTICE.md](NOTICE.md) for third-party attribution.
