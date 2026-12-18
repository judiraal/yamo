# Yet Another Memory Optimization (YAMO)

YAMO 1.1.0 targets Minecraft Java 1.21.1 on NeoForge and Java 21. It reduces
retained memory in packs with nested JARs and defers Minecraft's DataFixerUpper
(DFU) when nothing needs it. It can run on a client or a dedicated server.

## Upgrading from 1.0.x

Back up worlds and `options.txt` before testing on an existing instance. Close
the game or server, replace the previous YAMO JAR and keep
`config/yammo-common.toml`. Existing keys are supported. NeoForge adds missing
settings. Restart after changing startup options. Clients and servers each
read their own local config.

A schema request now always receives Minecraft's real schema for that version.
Mods that ask for one early can bring forward the cost of building DFU. This
also applies to schema validation in development environments. The old
placeholder schema could break mods adding their own data migrations.

When Structurize is installed, YAMO lets Minecraft build its own DataFixerUpper
at startup so Structurize can check the latest schema. Leave `lazyDFU` enabled
to keep the structure cache. YAMO's JAR and ZIP settings are independent.
This does not restore blocks that an old blueprint references by a removed ID.

## Configuration

| Key | Default | Effect |
| --- | --- | --- |
| `lazyDFU` | `true` | Startup. Without Structurize, delay the original factory until a schema, a migration or an explicit optimization needs it. Setting this to false skips all three DFU-related mixins, including the structure cache. |
| `offloadJars` | `true` | Startup. Transfer supported in-memory nested JARs to verified disk files. |
| `deduplicateZipIndexes` | `true` | Startup. Share byte-identical ZIP central directories. |
| `autoStructureUpgrade` | `true` | Cache older Minecraft structure conversions when `lazyDFU` is enabled, including with Structurize. A cache miss can start a gradual scan on the server. |
| `asyncStructureUpgrade` | `false` | Compress and write snapshots on a bounded worker. The scan accesses the world on the server thread in both modes. |
| `displayStructureUpgradeMessage` | `true` | Show scan progress to the singleplayer owner. |
| `fixMemoryIssues` | `true` | Master switch for the two optional equipment integrations below. |
| `optimizeCuriosLookup` | `true` | Use a live item predicate to avoid allocating a default stack and computing a cache key. |
| `optimizeInvisibilityRing` | `true` | Check the local player's current Iron's Spells invisibility ring directly through Curios. |
| `removeFunctionDatapacks` | `[]` | Advanced gameplay setting. Omit listed namespaces from function tag lookups and from scheduling individual functions. Direct function calls remain available. Reload datapacks after changes. |

The three startup switches are read before normal config events. A missing file
uses defaults. A read or parse failure disables these optimizations for that
launch. NeoForge still handles its own config validation and errors.

## Storage and compatibility

* The JAR pass runs once during setup. It relies on private Java 21 and loader
  internals. YAMO skips unsupported layouts, busy filesystems and failed cache
  writes. Look for the moved JAR count and shared index bytes in the log.
  These numbers describe data processed. Actual heap savings vary by pack.
* Minecraft selects the world file or datapack and owns mutable templates.
  YAMO no longer replaces that repository or expires edited templates after ten
  seconds. Other mods can still change its retention policy.
* The structure cache covers only the DFU conversion inside Minecraft's
  structure reader. The key includes source contents, source and target data
  versions and the loaded mod IDs and versions. Current and future data bypass
  the cache. Mod hooks around the conversion still run. The old cache keyed by
  structure name is ignored. Large templates or a full write queue can skip
  caching. An actual migration failure is passed back to the caller.
* While the game and server are closed, YAMO's entries under `cache/mods`
  and `cache/structures/v2` can be removed. They are disposable. Clear the
  structure cache if replacing a mod with a different migration implementation
  under the same mod version. Keep world data separate from these caches.
* To diagnose a migration problem, set `lazyDFU = false` and restart. For ZIP
  issues, disable `offloadJars` and `deduplicateZipIndexes` independently.
  Include the relevant versions, startup settings and first error in an
  [issue report](https://github.com/judiraal/yamo/issues).

## Verification

The Gradle `check` and `build` tasks include `contractTests`. The tests use
Minecraft's DFU and Java 21 ZIP filesystems and write only temporary test data.
See [1.1.0 verification](docs/1.1.0-verification.md) for the integration
matrix, known limitations and remaining checks.
