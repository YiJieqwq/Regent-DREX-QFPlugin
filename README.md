# Regent-DREX

**English** | [中文](README.zh-CN.md)

> A QQ group administration command system — built on the DREX command-routing architecture, a sibling of Corax Strata.

## Introduction

Regent-DREX is a group management tool running in the QFun environment, built on a registry + argument-parser architecture.
Default commands use the `/` prefix. Specify members with a mention or a QQ number.

## Quick Start

### Installation

1. Extract the release asset `Regent-DREX-v*-release.zip` into the QFun plugin directory. When upgrading, keep `config/` and any customized `messages.json`.
2. In the target group, open QFun’s floating menu and select **群管菜单 → 启用群管**, or send `/on`
3. Send `/help` in that group to receive the complete command guide as a QQ image message

### Group menu

Select **群管菜单** in QFun’s floating menu in a group chat. The menu follows Android’s light or dark mode and shows the group name, number, and moderation status. Tap a feature row or slide its switch to save the setting for that group. Select **名单与投票** below the switches to view current mutes, the group blacklist, the global delegate list, or the current vote.

Long-press a group message and select **管理此成员** to mute its sender for a preset duration, unmute them, kick them, or kick and blacklist them. The confirmation for removal shows the group and QQ account numbers. Menu actions use the host account’s permissions and display results on the local device.

### Basic Setup

```
/on                  # Enable administration in this group
/on                  # Repeated enable → "already enabled"
/off                 # Disable administration in this group
/admin add @someone  # Add a delegate
```

## Commands

```
/mute @someone <duration> <reason (optional)>
/mute all
/mute list

/unmute @someone
/unmute all

/kick @someone <reason (optional)>

/ban @someone <reason (optional)>
/ban list
/ban list rm @someone

/recall                  # Reply to the target message
/recall <count> @someone

/admin add @someone
/admin rm @someone
/admin list
/admin clear

/alliance add
/alliance rm

/fban @someone <reason (optional)>
/unfban @someone <cause (optional)>

/vote kick|ban|fban @someone [reason]
/vote mute @someone <duration> [reason]
/vote status
/vote cancel
/yes
/vote set count <votes>
/vote set timeout <seconds>

/toggle <feature> on|off
/set <key> <value>
/status
/reload
/help
```

Bulk recall searches messages received while moderation is enabled. By default, the plugin keeps the IDs, senders and timestamps of the last 300 messages per group in memory and selects up to 20 messages from the last 24 hours per request. QQ applies its own permissions and time limits. Delegates can recall messages only from identified, unprotected senders.

`/ban list rm` and automatic delegate removal apply only to the plugin’s blacklist for that group. Use `/unfban` separately for alliance bans. QQ manages its own block list.

## Arguments

| Type | Format | Example |
|------|------|------|
| Duration | `30s` `15m` `2h` `1d` | `/mute @Alice 30m` |
| User | `@someone` or a UIN | `/kick @Alice` or `/kick 123456` |
| Reason | Any text, placed last | `/kick @Alice advertising` |

Commands that act on multiple members accept consecutive targets. Use `--` when a reason starts with a mention or QQ number. For example, `/kick @Alice -- @Bob confirmed the report` only kicks Alice.

Voting defaults to off, including in groups upgraded without a saved vote setting. The host or a delegate can send `/toggle vote on` in a group to enable voting there. Each group can have one active vote. Its initiator, the host, or a delegate can use `/vote cancel`. Turning voting off also cancels that group’s active vote immediately.

In a group with voting enabled, the host or a delegate can use `/vote set count` (2–50 votes, default 3) and `/vote set timeout` (10–3600 seconds, default 60). Both settings apply to future votes across all groups.

## Feature Toggles

| Feature | Description | Example |
|--------|------|------|
| `muteonat` | Mute someone for mentioning the bot | `/toggle muteonat on` |
| `autoban` | Blacklist members who leave during an active individual mute | `/toggle autoban on` |
| `selftitle` | Self-service titles | `/toggle selftitle off` |
| `unmutedelegate` | Auto-unmute a muted delegate | `/toggle unmutedelegate on` |
| `unbandelegate` | Remove delegates from the plugin’s blacklist for this group | `/toggle unbandelegate on` |
| `vote` | Enable voting in this group, off by default | `/toggle vote on` |
| `voterecall` | Recall the previous vote update when posting a new one | `/toggle voterecall on` |

## Configuration Keys

Edit `messages.json` in the plugin directory to customize commands and replies. For example, set `mute` under `commands` to `["/mute", "/禁"]` to enable both spellings. The first one is the primary command. The plugin checks for updates on incoming messages or menu access. The host can also use `/reload` in an enabled group. The help image shows default commands.

| key | Type | Description | Example |
|-----|--------|------|------|
| `mutetime` | Seconds | Default duration for mention-triggered mutes | `/set mutetime 86400` |
| `mutescan` | 10–3600 seconds | Global delegate mute check interval, default 60 seconds | `/set mutescan 10` |
| `banscan` | 10–3600 seconds | Global delegate blacklist check interval, default 60 seconds | `/set banscan 60` |

## Permission Model

| Role | Allowed commands |
|------|-----------|
| Host | All commands (`/on` `/off` `/admin` `/alliance` `/reload` are host-only) |
| Delegate | `/mute` `/unmute` `/kick` `/ban` `/recall` `/fban` `/unfban` `/toggle` `/set` `/status`, manage vote settings, cancel votes |
| Member | `/help`, start or view a vote, vote with `/yes`, and cancel their own vote when voting is enabled |

### Protection Rules

- The host can never be acted on by any administrative command
- Once added, a delegate enters a protected pool: **nobody** (including the host) can act on a delegate via `/mute` `/kick` `/ban`
- A delegate cannot act on another delegate
- Kicks and bans require the host QQ account to be the owner or an administrator in the affected group and the target to be a regular member. The plugin skips the action if either role is unknown. It checks again when a vote passes, in each alliance group, and when a blacklisted member joins. The host and delegates can still view the group blacklist with `/ban list`.
- In disabled groups, management commands such as `/reload` are silent. The host can enable moderation with `/on`.
- Unknown commands → silently ignored, no message sent
- Repeated `/on` `/off` → a notice that it is already enabled/disabled

## Reply Format

```
Muted! User: Alice(123456) Duration: 30m Reason: spamming By: [atUin=789012]
```

`[atuin=xxx]` renders in QQ as a blue, clickable mention.

## Event Listeners

| Event | Behavior |
|------|------|
| User joins group | Checks the leave-blacklist and alliance ban list; kicks automatically on a hit |
| User leaves group | When leave-blacklisting is on, adds members whose individual mute is still active to this group’s blacklist |
| User gets muted | When auto-unmute-delegates is on, unmutes a delegate who was muted |

Automatic unmuting uses the host QQ account’s group permissions and applies to individual mutes. The plugin requests an unmute as soon as it receives the mute event. In groups with moderation and delegate auto-unmute enabled, it also checks QQ’s mute list every 60 seconds by default. This catches missed events even while the host stays in a silent chat. The plugin also checks existing mutes when the feature or group administration is enabled, when the plugin reloads, and when the host enters the group chat.

Each attempt to clear a mute can submit up to three requests. If QQ still has not confirmed the result, background checks wait a minute before trying again. If QQ reports that the host is still a regular member, the plugin waits for moderation privileges to return. Search the plugin’s `log.txt` for `自动解禁未确认` to see the group, member, and available diagnostics.

## Storage Layout

```
config/
├── enabled_sessions.txt    # Sessions where administration is enabled
├── delegates/list.txt      # Delegate list
├── banlist/{group}.txt     # Leave-blacklist per group
├── group_config/{group}.json # Per-group settings
├── alliance.txt            # Alliance group list
├── fban_list.txt           # Alliance ban list
└── global_config.json      # Global configuration
```

## Author

YiJieqwq — released under the MIT License.
