# AzLink

[![Tests](https://img.shields.io/github/actions/workflow/status/Azuriom/AzLink/build.yml?branch=master&style=flat-square)](https://github.com/Azuriom/AzLink/actions/workflows/build.yml)
[![Chat](https://img.shields.io/discord/625774284823986183?color=5865f2&label=Discord&logo=discord&logoColor=fff&style=flat-square)](https://azuriom.com/discord)

AzLink is a plugin to link a Minecraft or Hytale server or proxy with [Azuriom](https://azuriom.com/).

This plugin currently supports the following platforms:
* [Bukkit/Spigot/Paper/Folia](https://papermc.io/)
* [BungeeCord](https://github.com/SpigotMC/BungeeCord)
* [Sponge](https://www.spongepowered.org/)
* [Velocity](https://velocitypowered.com/)
* [Nukkit](https://cloudburstmc.org/articles/)
* [Hytale](https://hytale.com/)
* [Fabric](https://fabricmc.net/)
* [Forge](https://files.minecraftforge.net/)
* [NeoForge](https://neoforged.net/)

> [!NOTE]
> Code for Fabric, Forge and NeoForge versions of AzLink is available in the [dev/mods branch](https://github.com/Azuriom/AzLink/tree/dev/mods).

## SkyHand fork: paying an exact amount with `/azlink money take`

```
/azlink money take <player> <amount> [reason] [-then <command>] [-else <command>]
```

Takes exactly `<amount>` from the website balance (tokens) of the player, or nothing, and runs a console command depending on the result. It works from any menu or plugin which can run a console command, nothing in it is specific to one plugin.

* The website never refuses a removal: it takes what the player has. AzLink reads the old and the new balance in the answer, and when less than the amount was taken it gives that part back at once (reason `<reason> (refund)`).
* The payments of one player run one after the other, so two clicks at the same time can never both be paid with the same tokens.
* `-then <command>`: run when the exact amount was taken. `-else <command>`: run when it was not (not enough tokens, unknown player, website unreachable). Both run in the console, on the main thread of the server, after the answer of the website. The reason stops at the first `-then` or `-else`; a command goes up to the next `-then` / `-else` or the end of the line.
* When the website cannot be reached nothing is considered paid and the `-else` command runs. The server log says it clearly; a refund which fails is logged as `REFUND FAILED` with the player and the amount.
* The sender of the command gets the result in the console, like the other `money` actions.

Example from a menu: `[console] azlink money take %player_name% 10 Decoration chair -then shde give %player_name% chair -else tell %player_name% Not enough tokens`

## Setup

### Download

The latest version of AzLink can be downloaded from [AzLink download page](https://azuriom.com/en/azlink).

## Installation

Download AzLink, add it to the `plugins` or `mods` folder of your server, and restart your server.

## Building

AzLink uses [Gradle](https://gradle.org/) for dependency management and builds.

Java **25** JDK or newer is required.

### Compiling from source

```sh
./gradlew build
```

The output JAR files are located in `universal/build/libs` and `universal-legacy/build/libs`.

## PlaceholderAPI Placeholders

On Bukkit-based servers (Spigot, Paper, Folia, ...), AzLink supports [PlaceholderAPI](https://placeholderapi.com/).

By default, the available placeholders are:
* `%azlink_money%`: the amount of money the player has on the Azuriom website

When the shop and/or vote plugins are installed on your Azuriom website, the integration can be enabled in the `config.yml` of the plugin.

### Vote Placeholders
* `%azlink_vote_can_total%`: number of vote sites the player can currently vote on
* `%azlink_vote_can_[id]%`: whether the player can vote on vote site with given ID
* `%azlink_vote_can_[id]_delay%`: delay before player can vote on vote site with given ID
* `%azlink_vote_can_[id]_timestamp%`: date and time when player can vote on vote site with given ID
* `%azlink_vote_user_votes%`: number of votes the player has made this month
* `%azlink_vote_user_position%`: player's position in current month vote ranking
* `%azlink_vote_sites_count%`: number of vote sites enabled on the website
* `%azlink_vote_sites_[id]_name%`: name of vote site with given ID
* `%azlink_vote_sites_[id]_url%`: URL of vote site with given ID
* `%azlink_vote_top_[position]_name%`: name of player at given position in vote ranking
* `%azlink_vote_top_[position]_votes%`: vote count of player at given position in ranking
* `%azlink_vote_goal_progress%`: number of votes currently counted toward the monthly vote goal
* `%azlink_vote_goal_target%`: total number of votes required to reach the monthly vote goal
* `%azlink_vote_goal_percentage%`: percentage progress toward the monthly vote goal
* `%azlink_vote_goal_progressbar%`: progress bar of recent votes toward the monthly vote goal

### Shop Placeholders
* `%azlink_shop_goal_progress%`: current progress of the shop goal this month
* `%azlink_shop_goal_total%`: total amount of the shop goal this month
* `%azlink_shop_goal_percentage%`: percentage progress of the shop goal this month
* `%azlink_shop_goal_progressbar%`: progress bar of the shop goal this month
* `%azlink_shop_top_[position]_name%`: name of top customer at given position this month
* `%azlink_shop_top_[position]_amount%`: amount spent by top customer at given position
* `%azlink_shop_top_[position]_currency%`: currency of top customer at given position
* `%azlink_shop_recent_[position]_name%`: name of recent purchase at given position
* `%azlink_shop_recent_[position]_amount%`: amount of recent purchase at given position
* `%azlink_shop_recent_[position]_currency%`: currency of recent purchase at given position
* `%azlink_shop_recent_[position]_timestamp%`: date and time of recent purchase at given position
