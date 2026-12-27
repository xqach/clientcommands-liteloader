# Fishing Cracker Changes (vs original LiteLoader port)

Upgrades `/cfish` from the original bite-only `FishingPredictor` to a full 1.12.2 multiplayer port of Earthcomputer's `clientcommands` `FishingCracker` (combining improvements from `2.4.9`, `2.7.9`, and `2.9.9` with 1.12.2-specific fixes).

## Summary of Changes

### Replaced
- **Removed** `src/main/java/net/earthcomputer/clientcommands/fishing/FishingPredictor.java`
- **Added** `src/main/java/net/earthcomputer/clientcommands/fishing/FishingCracker.java`

### Upgraded
- **`FishRandom.java`**: Replaced the 65,536-iteration brute-force UUID cracker with Earthcomputer's O(1) 4-step lattice solver (`FishRandom.getSeed(UUID)`).
- **`FishingCracker.java`**:
  - **Full 1.12.2 `EntityFishHook` simulation**: Exact line-for-line physics + RNG simulation (1.12.2's 32 `nextFloat()` `doWaterSplashEffect`, `shoot()`'s cached 4th `nextGaussian()`, `this.rand` bite `motionY`, and `(int)` `BlockPos` truncation) with a cached vanilla `LootTableManager` (`LootTableList.GAMEPLAY_FISHING`).
  - **Instant auto-recast (0 durability lost)**: Immediately retracts and recasts when the first bite window doesn't contain a matching goal instead of waiting 5–30s per bite.
  - **Splash-anchored multiplayer timing**: Schedules reel-ins directly from the Netty IO thread's `SPacketSoundEffect` (`ENTITY_BOBBER_SPLASH`) at `bite+0`, using live `serverMspt` measured from `SPacketTimeUpdate.getTotalWorldTime()` deltas and a nanosecond spin-wait thread sending `CPacketPlayerTryUseItem` directly. Includes pitch-verification and splash-pitch fallback recovery on rare mid-cast desyncs.
  - **Auto-calibration (`CombinedMedianEM`)**: Pairs fished `ItemStack` (`SPacketEntityMetadata`) with spawned XP orb value (`SPacketSpawnExperienceOrb`, `1..6`) over a 21-tick window `[-10, +10]` to auto-converge timing offset on multiplayer servers.
  - **AFK mode**: Automatic rethrow after 20 ticks (`RETHROW_COOLDOWN`) via `TaskManager`, with setup errors stopping cleanly instead of looping.
  - **Bobber-under-block check (`requireblock`, default ON)**: Ensures the bobber is trapped under a collidable block (lily pad, glass, trapdoor, slab, etc.) and doesn't pop out of water.
  - **Multiple goals + enchantment/curse exclusions**: Supports multiple goals, multi-enchantment requirements, fish subtypes (`fish:0`–`fish:3`), offhand rods, and `!curses` / `!<enchantment>` / `<enchantment> 0` exclusions.
- **`MixinNetHandlerPlayClient.java` & `MixinItemFishingRod.java`** (registered in `mixins.clientcommands.json` with Notch, SRG, and MCP descriptors):
  - Hooks `SPacketSpawnObject`, `SPacketTimeUpdate`, and `SPacketSoundEffect` on the Netty IO thread (`HEAD`), and `SPacketSpawnObject`, `SPacketEntityMetadata`, and `SPacketSpawnExperienceOrb` on the main thread (`TAIL`).
  - Captures `SPacketSpawnObject.getData()` at `HEAD` before vanilla 1.12.2 zeroes it via `packetIn.setData(0)` for `EntityFishHook`.
- **`FishCommand.java`**: Added `add`/`add-goal`, `list`, `remove`, `clear`, `mode <off|manual|afk|test>`, `requireblock [on|off]`, `status`, `offset [ms|reset]`, `!curses` / `!<enchantment>` syntax, and tab-completion while keeping `/cfish <item> [enchant] [level]` shorthand.
- **`LiteModClientCommands.java`**: Wired `FishingCracker.tick()` and `FishingCracker.onDisconnect()`, and removed the old `FishingPredictor` packet hooks.

## Quick Usage
- `/cfish test` — simulate a cast and verify sync + `underBlock=yes/no`
- `/cfish add enchanted_book mending 1 !curses` — add goal excluding curses
- `/cfish mode afk` (or `manual` / `off`) — switch fishing mode
- `/cfish requireblock on|off` — toggle bobber-under-block check
- `/cfish status` / `/cfish offset [ms|reset]` — inspect or adjust timing calibration
