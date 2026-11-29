<div align="center">

<img src="docs/logo.png" alt="Create: Essentials Logo" width="128" height="128" />

# Create: Essentials

**Create-inspired tiered Mechanical, Netherite, and Magnetic Backpacks with an integrated portable toolbox, Rotational & Precision Magnets, Create contraption & Display Link support, and optional Curios integration.**

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62B47A?style=flat-square&logo=minecraft&logoColor=white)](https://www.minecraft.net/)
[![NeoForge](https://img.shields.io/badge/NeoForge-21.1.219+-D96B27?style=flat-square)](https://neoforged.net/)
[![Create](https://img.shields.io/badge/Create-6.0.9+-C9973B?style=flat-square)](https://modrinth.com/mod/create)
[![Curios](https://img.shields.io/badge/Curios-Optional-7C5CBF?style=flat-square)](https://modrinth.com/mod/curios)
[![License: MIT](https://img.shields.io/badge/License-MIT-3B82F6?style=flat-square)](LICENSE)

</div>

---

## Core Features

### Tiered Backpacks
All backpacks provide **27 storage slots (9×3)**, can be worn in the **Chestplate slot** or the optional **Curios `back` slot**, and can be placed in the world as functional storage blocks.

* **Mechanical Backpack (`createessentials:mechanical_backpack`)** — Starter Create-styled backpack with 27 storage slots, an integrated portable toolbox, quick-transfer & sorting controls, and hover tooltip content previews.
* **Netherite Mechanical Backpack (`createessentials:netherite_backpack`)** — Fire- and lava-resistant upgrade crafted in a Smithing Table from a Mechanical Backpack, a Netherite Upgrade Smithing Template, and a Netherite Ingot.
* **Magnetic Backpack (`createessentials:magnetic_backpack`)** — Combines a Netherite Mechanical Backpack with a Precision Magnet into a single wearable/placeable unit:
  * **10-block item pull radius** with **3 Create filter slots** and **Whitelist / Blacklist** mode.
  * **Rotational & Backtank Charging:** Charge directly from a Create rotational shaft connected to the top (`+Y`) when placed in-world, or automatically drain air from a worn **Create Backtank** while carried.
  * **Lossless Upgrade Path:** Upgrading preserves your existing inventory, portable toolbox contents, dye color, custom name, and enchantments.

### Integrated Portable Toolbox, Restock & Dyeing
* **Portable Toolbox Row:** Built directly into every backpack, accessible via the quick radial wheel (`Alt`, using Create's Toolbox keybind).
* **Automatic Hotbar Restock:** Toggleable auto-restock refills linked hotbar slots (up to 32 items) from the backpack's toolbox row as you build.
* **Quick-Transfer & Sorting:** One-click buttons to transfer matching items to/from storage, consolidate partial stacks, and sort strictly the 27 storage slots by **Name**, **Mod**, or **Count**.
* **16 Dye Colors & Theme-Aware Tooltips:** Dye any backpack with any of the 16 Minecraft dyes for tinted models, dyed leather particles, and color-tinted 9×3 hover tooltip previews.
* **Dual UI Themes:** Switch between **VANILLA** (classic Minecraft gray container style, default) and **DARK** (custom dark beveled style) in the client config.

### Rotational & Precision Magnets
* **Rotational Magnet (`createessentials:rotational_magnet` — Tier 1):** Compact early-to-mid-game item magnet with a **5-block pull radius** and toggleable suction (`G`), no GUI required.
* **Precision Magnet (`createessentials:precision_magnet` — Tier 2):** Fire- and lava-resistant upgraded magnet with a **10-block pull radius**, **3 Create filter slots**, **Whitelist / Blacklist** toggle, and live remaining-time readout (`R` to open).
* **Kinetic & Backtank Power:** Both magnets hold **5 minutes** of base charge (up to **10 minutes** with Create's `Capacity III` enchantment). Place them in-world and attach Create rotational power to recharge, or carry a Create Backtank to top them up on the move.

### Create Contraptions & Automation
* **Placeable Blocks & Redstone Comparators:** Place backpacks and magnets in-world (`Sneak + Right-Click`). Placed backpacks emit standard redstone comparator signals based on inventory fill level.
* **Create Display Link Sources:** Attach a Display Link directly to a placed backpack to read:
  * **Backpack Fill Level** (`backpack_fill_level`) — percentage or progress bar
  * **Backpack Item Count** (`backpack_item_count`) — total item count
  * **Magnetic Charge** (`backpack_charge`) — remaining charge ratio *(Magnetic Backpack)*
* **Mounted Contraption Storage:** Placed backpacks register as native Create `MountedItemStorage`, allowing Trains, Bearings, Gantries, and Minecart Contraptions to use them as onboard storage.
* **Mechanical Arm Support:** Mechanical Arms can insert into and extract from placed backpacks directly.
* **Optional Curios API Support:** Equippable in the Curios `back` slot with full 3D back rendering and keybind support.

---

## Controls & Keybinds

All keybinds can be customized under **Options → Controls → Key Binds → Create: Essentials**:

| Default Key | Action | Description |
| :--- | :--- | :--- |
| **`B`** | **Open Backpack** | Opens your worn (Chestplate / Curios `back`) or carried backpack. |
| **`G`** | **Toggle Magnet** | Toggles item suction ON/OFF for a carried magnet or Magnetic Backpack. |
| **`R`** | **Open Magnet** | Opens the Precision Magnet filter & status GUI. |
| **`Alt`** | **Portable Toolbox Radial** | Uses Create's **Toolbox** keybind to open the portable toolbox radial wheel. |
| **`Sneak + Right-Click`** | **Place / Pick Up** | Places a held backpack or magnet in-world, or picks up a placed one while keeping all contents. |

---

## Recipes & Enchantments

### Progression Overview
| Item | Crafting Method | Ingredients |
| :--- | :--- | :--- |
| **Mechanical Backpack** | Crafting Table | 2× Leather, 1× Cogwheel, 2× Chest, 1× Any Create Toolbox, 2× Andesite Casing, 1× Brass Ingot |
| **Netherite Mechanical Backpack** | Smithing Table | Netherite Upgrade Template + Mechanical Backpack + Netherite Ingot |
| **Rotational Magnet** | Crafting Table (3×3) | 4× Iron Ingot, 1× Cogwheel, 2× Andesite Alloy, 1× Shaft, 1× Redstone |
| **Precision Magnet** | Create Mechanical Crafting (3×3) | 2× Precision Mechanism, 1× Nether Star, 2× Electron Tube, 1× Rotational Magnet, 2× Brass Ingot, 1× Netherite Ingot |
| **Magnetic Backpack** | Crafting Table (3×3) | 1× Netherite Mechanical Backpack, 1× Precision Magnet, 2× Precision Mechanism, 2× Electron Tube, 2× Brass Casing, 1× Sturdy Sheet *(preserves contents, toolbox, dye, name, filters, and enchantments)* |
| **Dyed Backpacks** | Crafting Table | Any Backpack + Any of the 16 Minecraft Dyes |

### Enchantments
* **Capacity (`create:capacity` I–III):** Applicable to the **Rotational Magnet**, **Precision Magnet**, and **Magnetic Backpack**. Scales maximum charge duration from **5 minutes** (un-enchanted) up to **10 minutes** (Capacity III).

---

## Configuration

Client settings are stored in `config/createessentials-client.toml` and can also be edited in-game via NeoForge's **Mods → Create: Essentials → Config** screen:

| Option | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `uiTheme` | `VANILLA` \| `DARK` | `VANILLA` | Selects the visual style for all backpack and magnet GUIs (`VANILLA` = classic Minecraft gray, `DARK` = custom dark beveled theme). |

---

## Installation

### Requirements
* **Minecraft:** `1.21.1`
* **NeoForge:** `21.1.219` or newer
* **Create:** `6.0.9` or newer
* **Curios API *(Optional)*:** `9.2.0+1.21.1` or newer

Drop the `createessentials-1.0.0.jar` file into your instance's `mods/` folder alongside Create (and optionally Curios).

---

## Building from Source

Requires **JDK 21**.

```bash
git clone https://github.com/frostbane-dev/Create-Essentials.git
cd Create-Essentials
./gradlew build
```

The compiled mod JAR will be output to `build/libs/createessentials-1.0.0.jar`.

---

## Recent Updates & Changelog

### Magnet Balance & Recipe Progression Update
* **Fire- & Lava-Proof Precision Magnet:** Added `.fireResistant()` to `PrecisionMagnet` so it survives lava and fire like Netherite gear (Tier 1 `RotationalMagnet` remains non-fireproof).
* **Restored Tier 1 Magnet Radius:** Restored `RotationalMagnet` pull radius from `2` blocks back to `5` blocks (`PrecisionMagnet` and `MagneticBackpack` remain at `10` blocks).
* **Early-to-Mid-Game Rotational Magnet Recipe:** Converted `rotational_magnet.json` to a standard 3×3 Crafting Table recipe (`minecraft:crafting_shaped`) using Iron Ingots, Andesite Alloy, Cogwheel, Shaft, and Redstone.
* **Late-Game Magnetic Backpack Recipe:** Upgraded `magnetic_backpack_from_netherite.json` to a full 3×3 shaped recipe requiring a Netherite Mechanical Backpack, Precision Magnet, 2× Precision Mechanisms, 2× Electron Tubes, 2× Brass Casings, and 1× Sturdy Sheet while preserving all stored items, toolbox contents, dye color, custom name, filters, and enchantments.

---

## License

**Create: Essentials** is licensed under the [MIT License](LICENSE) © 2026 StackUltra (`frostbane-dev`).
