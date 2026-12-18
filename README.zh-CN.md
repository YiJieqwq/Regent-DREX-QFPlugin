# Regent-DREX

[English](README.md) | **中文**

> QQ 群管指令系统 — 基于 DREX 指令路由架构，与墨鸦 Strata 同源。

## 简介

Regent-DREX 是一个运行在 QFun 环境下的群管理工具，采用注册表 + 参数解析器架构。
默认指令以 `/` 开头，可以通过 `@用户` 或 QQ 号指定成员。

## 快速开始

### 安装

1. 将 Release 中的 `Regent-DREX-v*-release.zip` 解压至 QFun 插件目录。升级时保留 `config/` 和自行修改过的 `messages.json`
2. 在目标群打开 QFun 悬浮窗，点「群管菜单」→「启用群管」，也可发送 `/on`
3. 在群里发送 `/help`，插件会以 QQ 图片消息发送完整指令速查图

### 群管菜单

在目标群的 QFun 悬浮窗点 **群管菜单**。菜单跟随系统浅色或深色模式，顶部显示群名、群号和启用状态。点按功能行或滑动开关即可保存本群设置。开关下方的「名单与投票」可查看禁言名单、本群黑名单、全局代管名单及当前投票。

长按成员发出的一条群消息，点 **管理此成员**，可选择禁言时长、解禁、踢出或踢出并拉黑。踢出前会显示群号和成员 QQ 号供确认。菜单使用当前宿主 QQ 的权限，设置、查询和操作结果显示在本机。

### 基础配置

```
/on                  # 启用本群群管
/on                  # 重复启用 → 提示“无需重复开启”
/off                 # 禁用本群群管
/admin add @someone  # 添加代管
```

## 指令

```
/mute @someone <时间> <理由(可选)>
/mute all
/mute list

/unmute @someone
/unmute all

/kick @someone <理由(可选)>

/ban @someone <理由(可选)>
/ban list
/ban list rm @someone

/recall                  # 回复目标消息时发送
/recall <条数> @someone

/admin add @someone
/admin rm @someone
/admin list
/admin clear

/alliance add
/alliance rm

/fban @someone <理由(可选)>
/unfban @someone <原因(可选)>

/vote kick|ban|fban @someone [理由]
/vote mute @someone <时间> [理由]
/vote status
/vote cancel
/yes
/vote set count <票数>
/vote set timeout <秒>

/toggle <功能名> on|off
/set <key> <value>
/status
/reload
/help
```

批量撤回只查找启用群管后收到的消息。每群默认在内存中缓存最近 300 条的编号、发送人和时间，批量请求默认限 24 小时内、每次最多 20 条。QQ 根据权限和时限处理请求。代管只能撤回已确认来自普通成员的消息。

`/ban list rm` 和自动解黑只清理插件本群的名单。联盟封禁用 `/unfban` 单独解除，QQ 原生黑名单由 QQ 管理。

## 参数

| 类型 | 格式 | 示例 |
|------|------|------|
| 时间 | `30s` `15m` `2h` `1d` | `/mute @张三 30m` |
| 用户 | `@某人` 或 `UIN` | `/kick @张三` 或 `/kick 123456` |
| 理由 | 任意文本，放在最后 | `/kick @张三 广告` |

支持多个目标的指令可以连续指定成员。理由若以艾特或 QQ 号开头，可用 `--` 标出理由的起点。例如 `/kick @张三 -- @李四 已核实` 只会踢出张三。

投票默认关闭，升级后没有设置过投票开关的群也按关闭处理。宿主或代管可在目标群发送 `/toggle vote on` 开启。每个群同时只能有一场投票。发起人、宿主或代管可用 `/vote cancel` 取消，关闭本群投票也会立即取消当前投票。

宿主或代管可在已开启投票的群使用 `/vote set count`（2–50 票，默认 3 票）和 `/vote set timeout`（10–3600 秒，默认 60 秒）。这两项设置对所有群后续发起的投票生效。

## 功能开关

| 功能名 | 说明 | 示例 |
|--------|------|------|
| `muteonat` | 艾特机器人即禁言 | `/toggle muteonat on` |
| `autoban` | 成员在个人禁言期内退群时自动拉黑 | `/toggle autoban on` |
| `selftitle` | 自助头衔 | `/toggle selftitle off` |
| `unmutedelegate` | 代管被禁言自动解禁 | `/toggle unmutedelegate on` |
| `unbandelegate` | 自动将代管移出插件的本群黑名单 | `/toggle unbandelegate on` |
| `vote` | 本群投票，默认关闭 | `/toggle vote on` |
| `voterecall` | 投票进度更新时撤回旧状态再发新状态 | `/toggle voterecall on` |

## 配置项

插件目录下的 `messages.json` 支持自定义指令和回复文案。将 `commands` 中的 `mute` 设置为 `["/mute", "/禁"]` 即可同时使用两种写法。第一项是主指令。保存后插件会在收到消息或打开菜单时检查更新，宿主也可以在已启用的群里发送 `/reload`。帮助图片列出默认指令。

| key | 值类型 | 说明 | 示例 |
|-----|--------|------|------|
| `mutetime` | 秒数 | 艾特禁言默认时长 | `/set mutetime 86400` |
| `mutescan` | 10～3600 秒 | 全局代管禁言补查间隔，默认 60 秒 | `/set mutescan 10` |
| `banscan` | 10～3600 秒 | 全局代管黑名单检查间隔，默认 60 秒 | `/set banscan 60` |

## 权限模型

| 角色 | 可执行指令 |
|------|-----------|
| 宿主 | 全部指令（`/on` `/off` `/admin` `/alliance` `/reload` 仅宿主） |
| 代管 | `/mute` `/unmute` `/kick` `/ban` `/recall` `/fban` `/unfban` `/toggle` `/set` `/status`，可管理投票设置和取消投票 |
| 成员 | `/help`，本群开启投票后可发起或查看投票、用 `/yes` 赞成，以及取消自己发起的投票 |

### 保护规则

- 宿主不可被任何管理指令操作
- 代管一旦添加即进入受保护池，**任何人**（包括宿主）都不能通过 `/mute` `/kick` `/ban` 操作代管
- 代管不能操作其他代管
- 执行踢出或封禁前，宿主 QQ 必须是操作所在群的群主或管理员，目标必须是普通成员。身份无法确认时跳过。投票发起和执行时都会检查，联盟封禁逐群检查，黑名单成员入群时也会复查。宿主和代管仍可用 `/ban list` 查看本群名单。
- 未启用群管时，`/reload` 等管理指令保持静默。宿主可用 `/on` 启用群管。
- 未知指令 → 直接忽略，不发任何消息
- 重复 `/on` `/off` → 提示已开启/已关闭

## 反馈格式

```
禁言成功! 用户: 张三(123456) 时长: 30m 理由: 刷屏 执行人:[atUin=789012]
```

`[atuin=xxx]` 在 QQ 中显示为蓝色可点击艾特。

## 事件监听

| 事件 | 行为 |
|------|------|
| 用户入群 | 检查退群黑名单和联盟封禁，命中则自动踢黑 |
| 用户退群 | 退群拉黑开启时，仅将退群时个人禁言仍有效的成员加入本群黑名单 |
| 用户被禁言 | 自动解禁代管开启时，检测代管被禁言则自动解禁 |

自动解禁使用宿主 QQ 在该群的权限，处理代管的个人禁言。收到禁言事件时立即请求解禁。已开启群管和「自动解禁代管」的群还会默认每 60 秒补查一次 QQ 禁言名单，即使一直停在群聊、没有新消息，也能发现漏报的禁言。开启功能、启用群管、重载插件或进入群聊时也会补查现有禁言。

每轮最多提交三次解禁请求。若仍无法确认，后台补查会等待一分钟再尝试。若 QQ 显示宿主仍是普通成员，插件会继续等待管理权限恢复。可在插件目录的 `log.txt` 搜索“自动解禁未确认”，查看对应群、成员和接口反馈。

## 存储结构

```
config/
├── enabled_sessions.txt    # 已启用群管会话列表
├── delegates/list.txt      # 代管列表
├── banlist/{群号}.txt       # 退群黑名单
├── group_config/{群号}.json # 群设置
├── alliance.txt            # 联盟群列表
├── fban_list.txt           # 联盟封禁列表
└── global_config.json      # 全局配置
```

## 作者

YiJieqwq 基于 MIT 协议开源
