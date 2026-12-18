// ==================== 简洁群管 — DREX 指令路由版 ====================
// 功能: /kick /ban /mute /unmute /admin /alliance /fban /unfban /toggle /set /status /help
// 存储: 文件系统（config/ 目录）
// 鉴权: 主人(owner) + 代管(delegate)

import java.io.*;
import java.util.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.regex.*;
import java.util.concurrent.*;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.net.*;
import org.json.*;
import java.lang.reflect.*;


// ==================== 文案与指令配置 ====================
class TextVars {
    Map values = new HashMap();
    public TextVars put(String key, Object value) {
        if (key != null) values.put(key, value == null ? "" : String.valueOf(value));
        return this;
    }
    public String get(String key) {
        Object v = values.get(key);
        return v == null ? null : String.valueOf(v);
    }
}

class MessagesConfig {
    JSONObject raw;
    Map messages = new HashMap();
    Map triggers = new HashMap();
    Map primary = new HashMap();
    Map featureNames = new HashMap();
    Map featureHints = new HashMap();
    Map voteTypes = new HashMap();
    Set definedIds = new HashSet();
}

volatile MessagesConfig msgConfig = null;
MessagesConfig defaultMsgConfig = null;
long msgConfigLastModified = -1L;
long msgConfigLastCheck = 0L;
volatile String msgConfigLastError = null;
Set msgConfigWarned = new HashSet();

String DEFAULT_MESSAGES_JSON =
    "{\"_readme\":\"commands 的值必须是以 / 开头的单个词，可写字符串或数组（首项为主指令，其余为别名）。messages 中 {xxx} 为占位符：{cmd}=当前主指令，{reasonPart}=自动带 ' 理由: xxx' 或为空，{extra}=附加信息。改完保存即可热加载，无需重启。\",\"version\":2,\"commands\":{\"mute\":[\"/mute\"],\"unmute\":[\"/unmute\"],\"kick\":[\"/kick\"],\"ban\":[\"/ban\"],\"admin\":[\"/admin\"],\"alliance\":[\"/alliance\"],\"fban\":[\"/fban\"],\"unfban\":[\"/unfban\"],\"set\":[\"/set\"],\"status\":[\"/status\"],\"toggle\":[\"/toggle\"],\"on\":[\"/on\"],\"off\":[\"/off\"],\"vote\":[\"/vote\"],\"yes\":[\"/yes\"],\"help\":[\"/help\"],\"recall\":[\"/recall\"],\"reload\":[\"/reload\"]},\"features\":{\"muteonat\":{\"name\":\"艾特禁言\",\"hint\":\"成员 @ 宿主时自动禁言\"},\"autoban\":{\"name\":\"禁言期间退群拉黑\",\"hint\":\"仅在成员个人禁言期间退群时生效\"},\"selftitle\":{\"name\":\"自助头衔\",\"hint\":\"成员发送「我要头衔…」设置头衔\"},\"unmutedelegate\":{\"name\":\"自动解禁代管\",\"hint\":\"代管被禁言时自动尝试解禁\"},\"unbandelegate\":{\"name\":\"自动解黑代管\",\"hint\":\"代管在黑名单中时自动移除\"},\"vote\":{\"name\":\"投票功能\",\"hint\":\"关闭时会取消本群正在进行的投票\"},\"voterecall\":{\"name\":\"投票状态单消息\",\"hint\":\"每次状态更新撤回旧消息再发新消息\"}},\"voteTypes\":{\"mute\":\"禁言\",\"kick\":\"踢出\",\"ban\":\"踢黑\",\"fban\":\"联盟封禁\"},\"messages\":{\"common.perm_denied\":\"权限不足\",\"common.session_disabled\":\"本群群管已停用\",\"common.owner_only\":\"权限不足: 仅主人可执行\",\"mute.perm_denied\":\"禁言失败: 权限不足\",\"mute.all_submitted\":\"已提交开启全体禁言请求 执行人: [atUin={operator}]\",\"mute.all_failed\":\"全体禁言失败: {error}\",\"mute.usage\":\"格式错误: {cmd} @用户 <时间> [理由]\\n时间格式: 15s(秒) / 30m(分) / 2h(时) / 1d(天)\",\"mute.time_too_long\":\"禁言失败: 时间不能超过30天\",\"mute.cannot_host\":\"禁言失败: 不能禁言宿主\",\"mute.cannot_delegate\":\"禁言失败: {targe" +
    "tName} 是代管，受保护\",\"mute.success\":\"禁言成功! 用户: {targetName}({target}) 时长: {time}{reasonPart} 执行人: [atUin={operator}]\",\"mute.failed\":\"禁言失败: {error}\",\"unmute.perm_denied\":\"解禁失败: 权限不足\",\"unmute.all_submitted\":\"已提交关闭全体禁言请求 执行人: [atUin={operator}]\",\"unmute.all_failed\":\"全体解禁失败: {error}\",\"unmute.usage\":\"格式错误: {cmd} @用户 或 {cmd} all\",\"unmute.success\":\"已解禁 {targetName}({target}) 执行人: [atUin={operator}]\",\"unmute.failed\":\"解禁失败: {error}\",\"kick.perm_denied\":\"踢出失败: 权限不足\",\"kick.usage\":\"格式错误: {cmd} @用户\",\"kick.cannot_host\":\"踢出失败: 不能踢出宿主\",\"kick.cannot_delegate\":\"踢出失败: {targetName} 是代管，受保护\",\"kick.success\":\"已踢出 {targetName}({target}){reasonPart} 执行人:[atUin={operator}]\",\"kick.failed\":\"踢出失败: {error}\",\"ban.perm_denied\":\"踢黑失败: 权限不足\",\"ban.usage\":\"格式错误: {cmd} @用户 或 {cmd} list\",\"ban.cannot_host\":\"踢黑失败: 不能拉黑宿主\",\"ban.cannot_delegate\":\"踢黑失败: {targetName} 是代管，受保护\",\"ban.success\":\"踢黑成功! 用户: {targetName}({target}){reasonPart} 执行人:[atUin={operator}]\",\"ban.failed\":\"踢黑失败: {error}\",\"ban.list_empty\":\"本群黑名单为空\",\"ban.list_header\":\"本群黑名单({count}人):\",\"ban.list_item\":\"{index}. {name}({uin})\",\"ban.list_footer\":\"使用 {cmd} list rm @用户 或 QQ号 解除拉黑\",\"ban.list_rm_usage\":\"格式错误: {cmd} list rm @用户 或 QQ号\",\"ban.list_rm_success\":\"已解除本群黑名单: {targetName}({target}) 执行人: [atUin={operator}]\",\"ban.list_rm_not_found\":\"{targetName}({target}) 不在本群黑名单中\",\"ban.list_rm_failed\":\"解除黑名单失败: {error}\",\"admin.owner_only\":\"权限不足: 仅主人可管理代管\",\"admin.list_empty\":\"当前没有代管\",\"admin.list_header\":\"代管列表({count}人):\",\"admin.list_item\":\"{index}. {n" +
    "ame}({uin})\",\"admin.cleared\":\"代管已全部清空 执行人: [atUin={operator}]\",\"admin.usage\":\"格式错误: {cmd} add|rm|list|clear @用户\",\"admin.usage_target\":\"格式错误: {cmd} {sub} @用户\",\"admin.cannot_host\":\"不能操作宿主\",\"admin.added\":\"已添加代管: {targetName}({target}) 执行人: [atUin={operator}]\",\"admin.already\":\"{targetName} 已经是代管了\",\"admin.save_failed\":\"未能保存代管名单，请检查插件日志\",\"admin.removed\":\"已删除代管: {targetName}({target}) 执行人: [atUin={operator}]\",\"admin.not_delegate\":\"{targetName} 不是代管\",\"alliance.owner_only\":\"权限不足: 仅主人可管理联盟\",\"alliance.added\":\"已添加联盟群: {group} 执行人: [atUin={operator}]\",\"alliance.removed\":\"已取消联盟群: {group} 执行人: [atUin={operator}]\",\"alliance.usage\":\"格式错误: {cmd} add|rm\",\"fban.perm_denied\":\"联盟封禁失败: 权限不足\",\"fban.usage\":\"格式错误: {cmd} @用户 [理由]\",\"fban.cannot_host\":\"联盟封禁失败: 不能封禁宿主\",\"fban.cannot_delegate\":\"联盟封禁失败: {targetName} 是代管，受保护\",\"fban.already\":\"该用户已被封禁，请勿再次封禁\",\"fban.failed\":\"联盟封禁失败: {error}\",\"fban.success\":\"联盟封禁 用户: {targetName}({target}){reasonPart} 执行人: [atUin={operator}]\",\"unfban.perm_denied\":\"解除封禁失败: 权限不足\",\"unfban.usage\":\"格式错误: {cmd} @用户 [原因]\",\"unfban.not_found\":\"该用户未被联盟封禁\",\"unfban.success\":\"解除联盟封禁 用户: {targetName}({target}){reasonPart} 执行人: [atUin={operator}]\",\"set.perm_denied\":\"权限不足\",\"set.usage\":\"格式错误: {cmd} <key> <value>\\n支持的 key: mutetime(秒) mutescan(秒) banscan(秒)\",\"set.mutetime_range\":\"时间需在 1~2592000 秒之间\",\"set.mutetime_done\":\"默认禁言时间已设为 {time} 执行人: [atUin={operator}]\",\"set.mutetime_usage\":\"格式错误: {cmd} mutetime <秒数>\",\"set.scan_range\":\"扫描间隔需在 10~3600 秒之间\",\"set.mutescan_done\":\"代管禁言扫" +
    "描间隔已设为 {seconds} 秒 执行人: [atUin={operator}]\",\"set.banscan_done\":\"代管黑名单扫描间隔已设为 {seconds} 秒 执行人: [atUin={operator}]\",\"set.scan_usage\":\"格式错误: {cmd} {key} <秒数>\",\"set.unknown\":\"未知配置: {key}\",\"status.report\":\"群状态:\\n艾特禁言: {muteonat} (默认{muteTime})\\n禁言期间退群拉黑: {autoban}\\n自助头衔: {selftitle}\\n自动解禁代管: {unmutedelegate} (每{muteScan}秒)\\n自动解黑代管: {unbandelegate} (每{banScan}秒)\\n投票功能: {vote}\\n投票状态单消息: {voterecall}\\n联盟群: {alliance}\",\"status.on\":\"开\",\"status.off\":\"关\",\"status.yes\":\"是\",\"status.no\":\"否\",\"session.already_on\":\"群管已启用，无需重复开启\",\"session.already_off\":\"群管未启用，无需重复禁用\",\"session.save_failed\":\"未能保存本群启用状态，请检查插件日志\",\"session.enabled\":\"群管已启用 执行人:[atUin={operator}]\",\"session.disabled\":\"群管已禁用 执行人:[atUin={operator}]\",\"session.plugin_stopped\":\"插件已卸载\",\"help.local_only\":\"在群聊中发送 {cmd} 获取完整指令图。\",\"help.image_missing\":\"指令图缺失或无法读取，请宿主重新解压完整插件包。\",\"help.image_failed\":\"指令图发送失败，请稍后重试。\",\"vote.feature_off\":\"本群投票已关闭，宿主或代管可用 {cmd} vote on 开启\",\"vote.not_found\":\"当前没有进行中的投票\",\"vote.cancel_perm\":\"仅发起人或管理员可取消投票\",\"vote.cancelled\":\"投票已取消 执行人:[atUin={operator}]\",\"vote.usage\":\"格式错误: {cmd} kick|ban|fban @用户 [理由]\\n{cmd} mute @用户 <时间> [理由]\",\"vote.protected\":\"投票失败: 宿主和代管受保护\",\"vote.mute_usage\":\"格式错误: {cmd} mute @用户 <时间> [理由]，时长为 1 秒至 30 天\",\"vote.busy\":\"本群已有投票进行中，请先结束或取消当前投票\",\"vote.start_failed\":\"投票失败: {reason}\",\"vote.start\":\"[投票] [atUin={operator}] 发起{typeName}投票\\n目标: {targetName}({target}){extra}\\n回复 {yesCmd} 投票 (需{required}票, {timeout}秒)\\n进度: [1/{required}] [atUin={operator}]\",\"vote.status\":\"[投票] {typeName}投票\\n" +
    "发起人: [atUin={operator}] ({operatorName})\\n目标: {targetName}({target})\\n进度: [{votes}/{required}] {voters}\\n剩余: {remaining}秒\",\"vote.progress\":\"[投票] 进度: [{votes}/{required}] {voters}\",\"vote.timeout\":\"❌ 投票未通过 [{votes}/{required}, 已超时]\\n目标: {targetName}({target})\",\"vote.ended_protected\":\"投票已结束，目标目前受保护\",\"vote.passed\":\"✅ 投票通过\\n{detail}\\n投票结果: {votes}/{required} 通过\\n投票人: {voters}\",\"vote.result.mute\":\"禁言成功! 用户: {targetName}({target}) 时长: {time}{reasonPart}\",\"vote.result.kick\":\"已踢出 {targetName}({target}){reasonPart}\",\"vote.result.ban\":\"踢黑成功! 用户: {targetName}({target}){reasonPart}\",\"vote.result.fban\":\"联盟封禁 用户: {targetName}({target}){reasonPart}\",\"vote.result_failed\":\"投票执行失败: {error}\",\"vote.set_perm\":\"权限不足\",\"vote.set_usage\":\"格式错误: {cmd} set count <数量> 或 {cmd} set timeout <秒>\",\"vote.count_range\":\"票数需在 2~50 之间\",\"vote.count_done\":\"投票所需票数已设为 {count} 执行人:[atUin={operator}]\",\"vote.count_usage\":\"格式错误: {cmd} set count <数字>\",\"vote.timeout_range\":\"超时需在 10~3600 秒之间\",\"vote.timeout_done\":\"投票超时已设为 {seconds}秒 执行人:[atUin={operator}]\",\"vote.timeout_usage\":\"格式错误: {cmd} set timeout <秒数>\",\"vote.set_unknown\":\"未知配置: {key}\\n可用: count timeout\",\"mutelist.unavailable\":\"暂时无法读取本群禁言名单\",\"mutelist.empty\":\"当前没有人被禁言\",\"mutelist.header\":\"禁言列表({count}人):\",\"mutelist.item\":\"{index}. {name}({uin})\",\"mutelist.footer\":\"输入序号可快速操作: 解禁/踢/踢黑\",\"mutelist.failed\":\"获取禁言列表失败: {error}\",\"toggle.perm_denied\":\"权限不足\",\"toggle.usage\":\"格式错误: {cmd} <功能名> on|off\\n功能: {features}\",\"toggle.bad_state\":\"格式错误: {cmd} {feature} on|off\"," +
    "\"toggle.unknown\":\"未知功能: {feature}\\n可用: {features}\",\"toggle.result_on\":\"{name}已开启{extra} 执行人: [atUin={operator}]\",\"toggle.result_off\":\"{name}已关闭{extra} 执行人: [atUin={operator}]\",\"toggle.save_failed\":\"未能保存本群设置，请检查插件日志\",\"toggle.vote_cancelled_extra\":\"，当前投票已取消\",\"recall.usage\":\"格式错误: {cmd} <条数> @用户，或回复一条消息发送 {cmd}\",\"recall.count_range\":\"条数需在 1~{max} 之间\",\"recall.cache_empty\":\"缓存中没有 {targetName} 的最近消息（仅记录启用群管后收到的消息）\",\"recall.done\":\"已撤回 {ok} 条 {targetName} 的消息（失败 {fail} 条）\",\"recall.quote_done\":\"已撤回被回复的消息\",\"recall.quote_failed\":\"撤回被回复的消息失败: {error}\",\"recall.quote_protected\":\"无法撤回受保护成员的消息\",\"recall.failed\":\"撤回失败: {error}\",\"reload.ok\":\"配置已重新加载\",\"reload.failed\":\"配置加载失败，已保留上一份有效配置: {error}\",\"reason.host_no_perm\":\"宿主在本群没有管理权限\",\"reason.host_unknown\":\"无法确认宿主在本群的身份\",\"reason.target_owner\":\"{target} 是本群群主，受保护\",\"reason.target_admin\":\"{target} 是本群管理员，受保护\",\"reason.target_unknown\":\"无法确认成员 {target} 在本群的身份\",\"reason.protected_target\":\"目标成员受保护\",\"reason.session_disabled\":\"本群群管已停用\",\"reason.vote_disabled\":\"本群投票已关闭\",\"reason.perm_denied\":\"权限不足\",\"time.seconds\":\"{n}秒\",\"time.minutes\":\"{n}分\",\"time.hours\":\"{n}小时\",\"time.days\":\"{n}天\",\"ban.list_save_failed\":\"未能保存黑名单\",\"vote.extra_time\":\"  时长: {time}\",\"vote.extra_reason\":\"\\n理由: {reason}\",\"vote.state_changed\":\"本群投票状态已变更，请重新发起\",\"recall.schedule_failed\":\"调度失败\"}}";

File getMessagesFile() {
    return new File(pluginPath, "messages.json");
}

String readTextFileUtf8(File f) throws Exception {
    FileInputStream in = new FileInputStream(f);
    try {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), "UTF-8");
    } finally { in.close(); }
}

void writeTextFileUtf8(File f, String text) throws Exception {
    if (f.getParentFile() != null && !f.getParentFile().exists()) f.getParentFile().mkdirs();
    Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
    try { w.write(text); } finally { w.close(); }
}

String normalizeTrigger(String raw) {
    if (raw == null) return null;
    String t = raw.trim();
    if (t.length() < 2 || !t.startsWith("/")) return null;
    if (t.matches(".*\\s.*")) return null;
    return t.toLowerCase(Locale.ROOT);
}

MessagesConfig parseMessagesConfig(String raw) throws Exception {
    JSONObject root = new JSONObject(raw);
    MessagesConfig cfg = new MessagesConfig();
    cfg.raw = root;
    JSONObject cmds = root.optJSONObject("commands");
    if (cmds != null) {
        Iterator it = cmds.keys();
        while (it.hasNext()) {
            String id = String.valueOf(it.next());
            if (id.startsWith("_")) continue;
            Object val = cmds.opt(id);
            ArrayList list = new ArrayList();
            if (val instanceof JSONArray) {
                JSONArray arr = (JSONArray) val;
                for (int i = 0; i < arr.length(); i++) list.add(arr.optString(i, ""));
            } else if (val != null) {
                list.add(String.valueOf(val));
            }
            String first = null;
            for (int i = 0; i < list.size(); i++) {
                String trig = normalizeTrigger(String.valueOf(list.get(i)));
                if (trig == null) continue;
                if (cfg.triggers.containsKey(trig) && !id.equals(cfg.triggers.get(trig))) continue;
                cfg.triggers.put(trig, id);
                if (first == null) first = trig;
            }
            if (first != null) {
                cfg.primary.put(id, first);
                cfg.definedIds.add(id);
            }
        }
    }
    JSONObject msgs = root.optJSONObject("messages");
    if (msgs != null) {
        Iterator it = msgs.keys();
        while (it.hasNext()) {
            String key = String.valueOf(it.next());
            if (key.startsWith("_")) continue;
            Object val = msgs.opt(key);
            if (val != null && !(val instanceof JSONObject) && !(val instanceof JSONArray)) {
                cfg.messages.put(key, String.valueOf(val));
            }
        }
    }
    JSONObject feats = root.optJSONObject("features");
    if (feats != null) {
        Iterator it = feats.keys();
        while (it.hasNext()) {
            String key = String.valueOf(it.next());
            JSONObject item = feats.optJSONObject(key);
            if (item == null) continue;
            String name = item.optString("name", "");
            String hint = item.optString("hint", "");
            if (!name.isEmpty()) cfg.featureNames.put(key, name);
            if (!hint.isEmpty()) cfg.featureHints.put(key, hint);
        }
    }
    JSONObject vts = root.optJSONObject("voteTypes");
    if (vts != null) {
        Iterator it = vts.keys();
        while (it.hasNext()) {
            String key = String.valueOf(it.next());
            String val = vts.optString(key, "");
            if (!val.isEmpty()) cfg.voteTypes.put(key, val);
        }
    }
    return cfg;
}

public void initMessagesConfig() {
    try { defaultMsgConfig = parseMessagesConfig(DEFAULT_MESSAGES_JSON); }
    catch (Exception e) { log("内置文案配置解析失败: " + e); }
    loadMessagesConfig(false);
}

public String loadMessagesConfig(boolean forced) {
    File f = getMessagesFile();
    String err = null;
    try {
        if (!f.exists()) {
            String pretty = DEFAULT_MESSAGES_JSON;
            try { pretty = new JSONObject(DEFAULT_MESSAGES_JSON).toString(2) + "\n"; }
            catch (Exception e0) { }
            writeTextFileUtf8(f, pretty);
            log("已生成默认文案配置: " + f.getAbsolutePath());
        }
        String raw = readTextFileUtf8(f);
        MessagesConfig parsed = parseMessagesConfig(raw);
        msgConfig = parsed;
        msgConfigLastModified = f.lastModified();
        msgConfigLastError = null;
    } catch (Exception e) {
        err = String.valueOf(e.getMessage());
        if (err == null || err.isEmpty() || "null".equals(err)) err = e.toString();
        msgConfigLastError = err;
        log("读取 messages.json 失败: " + err);
        if (msgConfig == null) msgConfig = defaultMsgConfig;
        msgConfigLastModified = f.exists() ? f.lastModified() : -1L;
    }
    msgConfigLastCheck = System.currentTimeMillis();
    return err;
}

public void ensureMessagesFresh() {
    long now = System.currentTimeMillis();
    if (now - msgConfigLastCheck < 1000L) return;
    msgConfigLastCheck = now;
    File f = getMessagesFile();
    long lm = f.exists() ? f.lastModified() : -1L;
    if (msgConfig == null || lm != msgConfigLastModified) loadMessagesConfig(false);
}

String tx(String key) {
    return tx(key, null);
}

String tx(String key, TextVars vars) {
    if (key == null) return "";
    String tpl = null;
    MessagesConfig c = msgConfig;
    if (c != null) {
        Object v = c.messages.get(key);
        if (v != null) tpl = String.valueOf(v);
    }
    if (tpl == null && defaultMsgConfig != null) {
        Object v = defaultMsgConfig.messages.get(key);
        if (v != null) tpl = String.valueOf(v);
    }
    if (tpl == null) {
        if (msgConfigWarned.add(key)) log("文案配置缺少键: " + key);
        return key;
    }
    if (vars == null) return tpl;
    return applyVars(tpl, vars);
}

String applyVars(String tpl, TextVars vars) {
    if (tpl == null) return "";
    if (vars == null || tpl.indexOf('{') < 0) return tpl;
    Matcher m = Pattern.compile("\\{([A-Za-z0-9_]+)\\}").matcher(tpl);
    StringBuffer sb = new StringBuffer();
    while (m.find()) {
        String name = m.group(1);
        String val = vars.get(name);
        if (val == null) val = m.group(0);
        m.appendReplacement(sb, Matcher.quoteReplacement(val));
    }
    m.appendTail(sb);
    return sb.toString();
}

String cmd(String id) {
    MessagesConfig c = msgConfig;
    if (c != null) {
        Object t = c.primary.get(id);
        if (t != null) return String.valueOf(t);
    }
    if (defaultMsgConfig != null) {
        Object t = defaultMsgConfig.primary.get(id);
        if (t != null) return String.valueOf(t);
    }
    return "/" + id;
}

String resolveCommand(String raw) {
    if (raw == null) return null;
    String t = raw.toLowerCase(Locale.ROOT);
    MessagesConfig c = msgConfig;
    if (c != null) {
        Object id = c.triggers.get(t);
        if (id != null) return String.valueOf(id);
    }
    if (defaultMsgConfig != null) {
        Object did = defaultMsgConfig.triggers.get(t);
        if (did != null) {
            String id = String.valueOf(did);
            if (c == null || !c.definedIds.contains(id)) return id;
        }
    }
    return null;
}

String featureName(String key) {
    MessagesConfig c = msgConfig;
    if (c != null) {
        Object v = c.featureNames.get(key);
        if (v != null) return String.valueOf(v);
    }
    if (defaultMsgConfig != null) {
        Object v = defaultMsgConfig.featureNames.get(key);
        if (v != null) return String.valueOf(v);
    }
    return key;
}

String featureHint(String key) {
    MessagesConfig c = msgConfig;
    if (c != null) {
        Object v = c.featureHints.get(key);
        if (v != null) return String.valueOf(v);
    }
    if (defaultMsgConfig != null) {
        Object v = defaultMsgConfig.featureHints.get(key);
        if (v != null) return String.valueOf(v);
    }
    return "";
}

String voteTypeLabel(String type) {
    MessagesConfig c = msgConfig;
    if (c != null) {
        Object v = c.voteTypes.get(type);
        if (v != null) return String.valueOf(v);
    }
    if (defaultMsgConfig != null) {
        Object v = defaultMsgConfig.voteTypes.get(type);
        if (v != null) return String.valueOf(v);
    }
    return type == null ? "投票" : type;
}

String featureListText() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < groupFeatureKeys.length; i++) {
        if (i > 0) sb.append(" ");
        sb.append(groupFeatureKeys[i]);
    }
    return sb.toString();
}

String optReasonPart(String reason) {
    if (reason == null || reason.isEmpty()) return "";
    return " 理由: " + reason;
}

public int getGlobalInt(String key, int def) {
    try { return Integer.parseInt(getGlobalConfig(key, String.valueOf(def))); } catch (Exception e) { return def; }
}

public int getScanIntervalSeconds(String key) {
    int v = getGlobalInt(key, 60);
    if (v < 10) v = 10;
    if (v > 3600) v = 3600;
    return v;
}

public long getDelegateMuteScanIntervalMs() { return getScanIntervalSeconds("delegate_mute_scan_interval") * 1000L; }
public long getDelegateBanScanIntervalMs() { return getScanIntervalSeconds("delegate_ban_scan_interval") * 1000L; }

public int getRecallMax() {
    int v = getGlobalInt("recall_max", 20);
    if (v < 1) v = 1;
    if (v > 50) v = 50;
    return v;
}

public long getRecallMaxAgeMs() {
    long sec = 86400L;
    try { sec = Long.parseLong(getGlobalConfig("recall_max_age", "86400")); } catch (Exception e) { }
    return sec <= 0L ? 0L : sec * 1000L;
}

public int getRecallCacheSize() {
    int v = getGlobalInt("recall_cache_size", 300);
    if (v < 50) v = 50;
    if (v > 1000) v = 1000;
    return v;
}


// ==================== 工具方法 ====================
public synchronized void appendLine(File f, String line) {
    try {
        if (!f.getParentFile().exists()) f.getParentFile().mkdirs();
        PrintWriter pw = new PrintWriter(new FileWriter(f, true));
        pw.println(line);
        pw.close();
    } catch (Exception e) { log("appendError: " + e); }
}

public synchronized ArrayList readLines(File f) {
    ArrayList list = new ArrayList();
    if (!f.exists()) return list;
    try {
        BufferedReader br = new BufferedReader(new FileReader(f));
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (!line.isEmpty()) list.add(line);
        }
        br.close();
    } catch (Exception e) { log("readError: " + e); }
    return list;
}

public synchronized void removeLine(File f, String target) {
    if (!f.exists()) return;
    try {
        ArrayList lines = readLines(f);
        lines.removeAll(Collections.singleton(target));
        PrintWriter pw = new PrintWriter(new FileWriter(f));
        for (Object l : lines) pw.println(l.toString());
        pw.close();
    } catch (Exception e) { log("removeError: " + e); }
}

public synchronized void overwriteLines(File f, ArrayList lines) {
    try {
        if (!f.getParentFile().exists()) f.getParentFile().mkdirs();
        PrintWriter pw = new PrintWriter(new FileWriter(f));
        for (Object l : lines) {
            if (l != null) pw.println(l.toString());
        }
        pw.close();
    } catch (Exception e) { log("overwriteError: " + e); }
}

public boolean containsLine(File f, String target) {
    ArrayList lines = readLines(f);
    return lines.contains(target);
}

public synchronized boolean addUniqueLine(File f, String target) {
    if (containsLine(f, target)) return false;
    appendLine(f, target);
    return containsLine(f, target);
}

// ==================== 文件路径 ====================
String getConfigDir() { return pluginPath + "/config"; }

File getDelegateFile() {
    File dir = new File(getConfigDir() + "/delegates");
    if (!dir.exists()) dir.mkdirs();
    return new File(dir, "list.txt");
}

File getBanFile(String groupId) {
    File dir = new File(getConfigDir() + "/banlist");
    if (!dir.exists()) dir.mkdirs();
    return new File(dir, groupId + ".txt");
}

File getAllianceFile() {
    return new File(getConfigDir() + "/alliance.txt");
}

File getFbanFile() {
    return new File(getConfigDir() + "/fban_list.txt");
}
    
File getEnabledFile() {
    return new File(getConfigDir() + "/enabled_sessions.txt");
}

public boolean isSessionEnabled(String groupId) {
    return containsLine(getEnabledFile(), groupId);
}

// ==================== 权限 ====================
public boolean isOwner(String uin) {
    return uin != null && uin.equals(myUin);
}

public boolean isDelegate(String groupId, String uin) {
    if (uin == null) return false;
    if (isOwner(uin)) return true;
    return containsLine(getDelegateFile(), uin);
}

public boolean isOwnerOrDelegate(String groupId, String uin) {
    return isOwner(uin) || isDelegate(groupId, uin);
}

public boolean isProtected(String groupId, String target, String operator) {
    if (target == null) return false;
    if (isOwner(target)) return true;                     // 宿主不可操作
    if (isDelegate(groupId, target)) return true;         // 代管不可操作（任何人都不行）
    return false;
}

public boolean canOperate(String groupId, String operator, String target) {
    if (operator == null || target == null) return false;
    if (isOwner(operator)) return true;
    if (isDelegate(groupId, operator) && !isDelegate(groupId, target) && !isOwner(target)) return true;
    return false;
}

public String getMemberRole(String groupId, String uin) {
    try {
        Object member = getMemberInfo(groupId, uin);
        if (member != null && member.role != null) return member.role.toString().trim().toUpperCase(Locale.ROOT);
    } catch (Exception e) { }
    return null;
}

public String removalBlockReason(String groupId, String target) {
    String hostRole = getMemberRole(groupId, myUin);
    if ("MEMBER".equals(hostRole)) return tx("reason.host_no_perm");
    if (!"OWNER".equals(hostRole) && !"ADMIN".equals(hostRole)) return tx("reason.host_unknown");
    String targetRole = getMemberRole(groupId, target);
    if ("MEMBER".equals(targetRole)) return null;
    if ("OWNER".equals(targetRole)) return tx("reason.target_owner", new TextVars().put("target", target));
    if ("ADMIN".equals(targetRole)) return tx("reason.target_admin", new TextVars().put("target", target));
    return tx("reason.target_unknown", new TextVars().put("target", target));
}

public void removeGroupMember(String groupId, String target, boolean blacklist, String operatorUin) {
    String reason = removalBlockReason(groupId, target);
    if (reason != null) throw new IllegalStateException(reason);
    if (pluginStopped || !isSessionEnabled(groupId)) throw new IllegalStateException(tx("reason.session_disabled"));
    if (isProtected(groupId, target, operatorUin)) throw new IllegalStateException(tx("reason.protected_target"));
    // 投票通过的操作由投票功能授权，直接指令还须核对执行人的当前权限。
    if (operatorUin == null) {
        if (!isEnabled(groupId, "vote")) throw new IllegalStateException(tx("reason.vote_disabled"));
    } else if (!canOperate(groupId, operatorUin, target)) throw new IllegalStateException(tx("reason.perm_denied"));
    kickGroup(groupId, target, blacklist);
}

public boolean listedForRemoval(String groupId, String target, boolean includeGroupList) {
    if (pluginStopped || !isSessionEnabled(groupId) || isProtected(groupId, target, myUin)) return false;
    return (includeGroupList && isEnabled(groupId, "autoban") && containsLine(getBanFile(groupId), target))
        || (isAllianceGroup(groupId) && isFbanUser(target));
}

public void removeListedMember(String groupId, String target, boolean includeGroupList) {
    if (!listedForRemoval(groupId, target, includeGroupList)) return;
    String reason = removalBlockReason(groupId, target);
    if (reason != null) throw new IllegalStateException(reason);
    if (listedForRemoval(groupId, target, includeGroupList)) kickGroup(groupId, target, true);
}

// ==================== 群组设置 (key-value) ====================
File getGroupConfigFile(String groupId) {
    File dir = new File(getConfigDir() + "/group_config");
    if (!dir.exists()) dir.mkdirs();
    return new File(dir, groupId + ".json");
}

public JSONObject readGroupSettings(File f) {
    if (!f.exists()) return new JSONObject();
    BufferedReader reader = new BufferedReader(new FileReader(f));
    StringBuilder contents = new StringBuilder();
    try {
        String line;
        while ((line = reader.readLine()) != null) contents.append(line).append("\n");
    } finally { reader.close(); }
    String raw = contents.toString().trim();
    return raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
}

public String getGroupConfig(String groupId, String key, String def) {
    try {
        return readGroupSettings(getGroupConfigFile(groupId)).optString(key, def);
    } catch (Exception e) { return def; }
}

public boolean setGroupConfig(String groupId, String key, String value) {
    File f = getGroupConfigFile(groupId);
    File pending = null;
    try {
        JSONObject json = readGroupSettings(f);
        if (value == null) json.remove(key);
        else json.put(key, value);
        pending = File.createTempFile("group-", ".tmp", f.getParentFile());
        Writer writer = new FileWriter(pending);
        try { writer.write(json.toString(2)); }
        finally { writer.close(); }
        if (!pending.renameTo(f)) throw new IOException("无法替换 " + f);
    } catch (Exception e) {
        if (pending != null) pending.delete();
        log("保存群设置失败 群=" + groupId + " " + e);
        return false;
    }
    return true;
}

public boolean isEnabled(String groupId, String feature) {
    return "on".equals(getGroupConfig(groupId, feature, "off"));
}

// ==================== 全局设置 ====================
File getGlobalConfigFile() {
    return new File(getConfigDir() + "/global_config.json");
}

public synchronized String getGlobalConfig(String key, String def) {
    File f = getGlobalConfigFile();
    if (!f.exists()) return def;
    try {
        BufferedReader br = new BufferedReader(new FileReader(f));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        JSONObject json = new JSONObject(sb.toString());
        return json.optString(key, def);
    } catch (Exception e) { return def; }
}

public synchronized void setGlobalConfig(String key, String value) {
    File f = getGlobalConfigFile();
    JSONObject json = new JSONObject();
    if (f.exists()) {
        try {
            BufferedReader br = new BufferedReader(new FileReader(f));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            json = new JSONObject(sb.toString());
        } catch (Exception e) { }
    }
    try {
        if (value == null) json.remove(key);
        else json.put(key, value);
        PrintWriter pw = new PrintWriter(new FileWriter(f));
        pw.print(json.toString(2));
        pw.close();
    } catch (Exception e) { log("setGlobalConfigError: " + e); }
}

// ==================== 联盟管理 ====================
public void addAllianceGroup(String groupId) {
    addUniqueLine(getAllianceFile(), groupId);
}

public void removeAllianceGroup(String groupId) {
    removeLine(getAllianceFile(), groupId);
}

public boolean isAllianceGroup(String groupId) {
    return containsLine(getAllianceFile(), groupId);
}

public ArrayList getAllianceGroups() {
    return readLines(getAllianceFile());
}

public void applyAllianceBan(String origin, String target) {
    List groups = getAllianceGroups();
    if (groups.isEmpty()) return;
    new Thread(new Runnable() {
        public void run() {
            for (Object group : groups) {
                String groupId = (String) group;
                if (pluginStopped) return;
                if (groupId == null || groupId.equals(origin)) continue;
                try {
                    removeListedMember(groupId, target, false);
                    Thread.sleep(200);
                } catch (InterruptedException e) { return; }
                catch (Exception e) { log("联盟封禁未执行 群=" + groupId + " 成员=" + target + " " + e); }
            }
        }
    }).start();
}

// ==================== 封禁用户管理 ====================
public synchronized void addFbanUser(String userUin, String reason) {
    File f = getFbanFile();
    String record = userUin + (reason != null && !reason.isEmpty() ? "|" + reason : "");
    // 判断是否已存在，存在则更新
    ArrayList list = readLines(f);
    boolean found = false;
    for (int i = 0; i < list.size(); i++) {
        String line = (String) list.get(i);
        if (line != null && line.startsWith(userUin + "|")) {
            list.set(i, record);
            found = true;
            break;
        } else if (line != null && line.equals(userUin)) {
            list.set(i, record);
            found = true;
            break;
        }
    }
    if (!found) list.add(record);
    overwriteLines(f, list);
}

public synchronized void removeFbanUser(String userUin) {
    File f = getFbanFile();
    ArrayList list = readLines(f);
    ArrayList newList = new ArrayList();
    for (Object o : list) {
        String line = (String) o;
        if (line != null && !line.startsWith(userUin + "|") && !line.equals(userUin)) {
            newList.add(line);
        }
    }
    overwriteLines(f, newList);
}

public boolean isFbanUser(String userUin) {
    File f = getFbanFile();
    ArrayList list = readLines(f);
    for (Object o : list) {
        String line = (String) o;
        if (line != null && (line.startsWith(userUin + "|") || line.equals(userUin))) return true;
    }
    return false;
}

public String getFbanReason(String userUin) {
    File f = getFbanFile();
    ArrayList list = readLines(f);
    for (Object o : list) {
        String line = (String) o;
        if (line != null && line.startsWith(userUin + "|")) {
            String[] parts = line.split("\\|", 2);
            if (parts.length > 1) return parts[1];
        }
    }
    return null;
}

// ==================== 成员信息 ====================
public String getMemberDisplayName(String groupId, String uin) {
    if (uin == null) return "未知";
    try {
        if (groupId != null && !groupId.isEmpty()) {
            Object mem = getMemberInfo(groupId, uin);
            if (mem != null && mem.uinName != null) return mem.uinName;
        }
        // 从好友列表查找
        List friends = getAllFriend();
        if (friends != null) {
            for (Object f : friends) {
                try {
                    String fuin = String.valueOf(f.getClass().getField("uin").get(f));
                    if (fuin.equals(uin)) {
                        String remark = (String) f.getClass().getField("remark").get(f);
                        if (remark != null && !remark.isEmpty()) return remark;
                        return (String) f.getClass().getField("name").get(f);
                    }
                } catch (Exception e2) { }
            }
        }
    } catch (Exception e) { }
    return uin;
}

// ==================== 反馈发送 ====================
public String getCurrentTime() {
    return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
}

public void sendFeedback(String groupId, String content) {
    if (pluginStopped) return;
    try {
        sendMsg(groupId, content, 2);
    } catch (Exception e) { log("sendFeedbackError: " + e); }
}

class CommandReply {
    long messageId;
    StringBuilder local;
    boolean hasQuote;
    long quoteMsgId;
    String quoteSenderUin;
    String quoteText;
}

public void sendReplyFeedback(String groupId, CommandReply reply, String content) {
    if (pluginStopped) return;
    if (reply.local != null) {
        if (reply.local.length() > 0) reply.local.append("\n");
        reply.local.append(content);
        return;
    }
    try {
        if (reply.messageId != 0) {
            sendReplyMsg(groupId, reply.messageId, content, 2);
        } else {
            sendMsg(groupId, content, 2);
        }
    } catch (Exception e) {
        sendMsg(groupId, content, 2);
    }
}

// ==================== 时间解析 ====================
public int parseTimeToSeconds(String timeStr) {
    if (timeStr == null || timeStr.isEmpty()) return 0;
    timeStr = timeStr.toLowerCase();
    try {
        if (timeStr.matches("\\d+[smhd]")) {
            char unit = timeStr.charAt(timeStr.length() - 1);
            long num = Integer.parseInt(timeStr.substring(0, timeStr.length() - 1));
            int factor = 1;
            if (unit == 'm') factor = 60;
            if (unit == 'h') factor = 3600;
            if (unit == 'd') factor = 86400;
            return (int) Math.min(num * factor, (long) Integer.MAX_VALUE);
        } else if (timeStr.matches("\\d+")) {
            return Integer.parseInt(timeStr);
        }
    } catch (Exception e) { }
    return 0;
}

public String formatTime(int seconds) {
    if (seconds < 60) return tx("time.seconds", new TextVars().put("n", seconds));
    if (seconds < 3600) return tx("time.minutes", new TextVars().put("n", seconds / 60));
    if (seconds < 86400) return tx("time.hours", new TextVars().put("n", seconds / 3600));
    return tx("time.days", new TextVars().put("n", seconds / 86400));
}

// ==================== 指令参数解析 ====================
class CommandArgs {
    String id;
    String trigger;
    String command;
    String subCommand;
    String subCommand2;
    String value;
    ArrayList targets = new ArrayList();
    String timeStr;
    int timeSeconds;
    int count;
    boolean hasCount;
    String reason;
}

Pattern mentionMarkers = Pattern.compile("(?i)@|\\[atUin=\\d+\\]");

public String normalizeArguments(String text) {
    return text.replaceAll("[\\s\\p{Z}]+", " ").trim();
}

// 只有 atList 时，/mute 用下一个艾特或时长确认多词昵称的结尾。
public String muteMentionText(String rest, String word) {
    int end = word.length();
    while (end < rest.length()) {
        int nextEnd = rest.indexOf(' ', end + 1);
        if (nextEnd < 0) nextEnd = rest.length();
        String next = rest.substring(end + 1, nextEnd);
        if (next.startsWith("@") || next.regionMatches(true, 0, "[atUin=", 0, 7)
                || next.matches("(?i)\\d+[smhd]")) return rest.substring(0, end);
        // 数字可能是昵称的一部分或另一个 QQ 号；不要猜测边界。
        if (next.matches("\\d{4,12}") || next.equals("--") || mentionMarkers.matcher(next).find()) break;
        end = nextEnd;
    }
    return null;
}

// atMap 的显示名可能有空格或重名。只有能定位到当前位置的艾特才可成为目标。
public String[] readMention(String rest, String word, String arguments, Map atMap, String orderedUin, boolean muteCommand) {
    if (rest.regionMatches(true, 0, "[atUin=", 0, 7)) {
        int end = rest.indexOf(']');
        if (end > 7) {
            String uin = rest.substring(7, end);
            if (uin.matches("\\d{4,12}")) return new String[] {uin, rest.substring(0, end + 1)};
        }
        return null;
    }
    if (!word.startsWith("@")) return null;

    String longest = "";
    ArrayList matches = new ArrayList();
    if (atMap != null) {
        for (Object key : atMap.keySet()) {
            String uin = String.valueOf(key);
            Object content = atMap.get(key);
            if (content == null || !uin.matches("\\d{4,12}")) continue;
            String label = normalizeArguments(content.toString());
            if (label.isEmpty()) continue;
            if (!label.startsWith("@")) label = "@" + label;
            if (label.length() < longest.length() || !(rest.equals(label) || rest.startsWith(label + " "))) continue;
            if (label.length() > longest.length()) matches.clear();
            longest = label;
            matches.add(uin);
        }
    }
    if (matches.contains(orderedUin)) return new String[] {orderedUin, longest};
    if (matches.size() == 1 && arguments.indexOf(longest) == arguments.lastIndexOf(longest)) {
        return new String[] {(String) matches.get(0), longest};
    }
    // 没有显示名映射时，仅在文本艾特与 atList 能逐一对应时按出现顺序取号。
    if (matches.isEmpty() && orderedUin != null && orderedUin.matches("\\d{4,12}")
            && (atMap == null || atMap.get(orderedUin) == null)) {
        if (mentionMarkers.matcher(word.substring(1)).find()) return null;
        String label = muteCommand ? muteMentionText(rest, word) : word;
        if (label != null) return new String[] {orderedUin, label};
    }
    return null;
}

public CommandArgs parseCommand(String text, List atList, Map atMap) {
    CommandArgs args = new CommandArgs();
    String[] head = text.split(" ", 2);
    String command = head[0].toLowerCase(Locale.ROOT);
    args.command = command;
    args.id = resolveCommand(command);
    args.trigger = command;
    if (args.id == null) return args;
    String id = args.id;
    String rest = head.length == 2 ? head[1] : "";
    String[] first = rest.split(" ", 2);
    String sub = first[0].toLowerCase(Locale.ROOT);
    if ("set".equals(id) || "admin".equals(id) || "alliance".equals(id) || "vote".equals(id)
            || ("mute".equals(id) && (sub.equals("all") || sub.equals("list")))
            || ("unmute".equals(id) && sub.equals("all")) || ("ban".equals(id) && sub.equals("list"))) {
        args.subCommand = sub;
        rest = first.length == 2 ? first[1] : "";
    }
    if ("ban".equals(id) && "list".equals(args.subCommand)) {
        String[] second = rest.split(" ", 2);
        if (second.length > 0 && "rm".equals(second[0].toLowerCase(Locale.ROOT))) {
            args.subCommand2 = "rm";
            rest = second.length == 2 ? second[1] : "";
        }
    }
    if ("set".equals(id)) {
        args.value = rest;
        return args;
    }
    if ("recall".equals(id)) {
        String[] c = rest.split(" ", 2);
        if (c.length > 0 && c[0].matches("\\d{1,2}")) {
            args.count = Integer.parseInt(c[0]);
            args.hasCount = true;
            rest = c.length == 2 ? c[1] : "";
        }
    }

    boolean singleTarget = "fban".equals(id) || "unfban".equals(id) || "vote".equals(id);
    String arguments = rest;
    Matcher mentions = mentionMarkers.matcher(arguments);
    int mentionCount = 0;
    boolean ordered = atList != null;
    while (mentions.find()) {
        String marker = mentions.group();
        if (ordered && marker.startsWith("[")) {
            String explicitUin = marker.substring(7, marker.length() - 1);
            ordered = mentionCount < atList.size() && explicitUin.equals(String.valueOf(atList.get(mentionCount)));
        }
        mentionCount++;
    }
    ordered = ordered && mentionCount == atList.size();
    int mentionIndex = 0;
    while (!rest.isEmpty()) {
        String word = rest.split(" ", 2)[0];
        String uin = word;
        if (!word.matches("\\d{4,12}")) {
            String orderedUin = ordered && mentionIndex < mentionCount ? String.valueOf(atList.get(mentionIndex)) : null;
            String[] mention = readMention(rest, word, arguments, atMap, orderedUin, "mute".equals(id));
            if (mention == null) {
                // 无法核实的目标不能导致一条多目标指令只执行一半。
                if (word.startsWith("@") || word.toLowerCase(Locale.ROOT).startsWith("[atuin=")) args.targets.clear();
                break;
            }
            uin = mention[0];
            word = mention[1];
            mentionIndex++;
        }
        if (!args.targets.contains(uin)) args.targets.add(uin);
        rest = rest.substring(word.length()).trim();
        if (singleTarget) break;
    }
    if ("mute".equals(id) || ("vote".equals(id) && "mute".equals(args.subCommand))) {
        String[] time = rest.split(" ", 2);
        if (time[0].matches("(?i)\\d+[smhd]")) {
            args.timeStr = time[0].toLowerCase(Locale.ROOT);
            args.timeSeconds = parseTimeToSeconds(args.timeStr);
            rest = time.length == 2 ? time[1] : "";
        }
    }
    if (rest.equals("--") || rest.startsWith("-- ")) rest = rest.substring(2).trim();
    if (!rest.isEmpty()) args.reason = rest;
    return args;
}

class TrackedOut {
    String text;
    long ts;
    long rev;
    boolean voteStatus;
}

class CachedMsg {
    long msgId;
    String senderUin;
    long ts;
    String text;
}

class VoteSession {
    String groupId;
    String type;
    String targetUin;
    String targetName;
    String reason;
    String timeStr;
    int timeSeconds;
    String initiatorUin;
    String initiatorName;
    Set yesVoters = new HashSet();
    int required;
    long deadline;
    TimerTask timeoutTask;
}

class PendingUnmute {
    String groupId;
    String userUin;
    int attempts;
    long muteUntil;
    boolean previouslyAbsent;
    boolean checkHostRole;  // 冷却期后再次尝试时检查宿主身份
    String lastError;
    TimerTask check;
}

class GroupState {
    int runningModerationJobs;  // 由 moderationJobs 的锁保护
    Queue waitingModerationJobs = new ArrayDeque();
    VoteSession vote;
    long voteRevision;
    Map mutedUntil = new HashMap();  // UIN -> 到期毫秒时间戳，0 表示已收到解禁事件
    boolean muteListLoaded;
    boolean refreshRunning;
    boolean refreshRequested;
    boolean refreshDelegates;
    Map pendingDepartures = new HashMap();  // 只在某次退群读取 QQ 名单期间保留标记
    Map pendingUnmutes = new HashMap();  // UIN -> 正在等待 QQ 确认的个人解禁
    Map unmuteRetryAfter = new HashMap();  // UIN -> 名单补查可再次提交请求的时间
    TimerTask delegateMuteScan;
    TimerTask delegateBanScan;
    long muteRevision;  // 名单查询期间若收到更新，丢弃较早的补查结果
    long lastChatUnmuteScan;
    LinkedList outbox = new LinkedList();  // 待回填 msgId 的自发消息
    ArrayDeque msgCache = new ArrayDeque(); // 最近群消息缓存（/recall 用）
    HashSet msgCacheIds = new HashSet();
    long voteStatusMsgId = 0L;
    long voteStatusRev = 0L;
    boolean voteStatusDirty = false;
    String voteStatusPendingText = null;
    boolean voteStatusPendingFinal = false;
    boolean voteStatusFlushScheduled = false;
    TimerTask voteStatusFlushTask = null;
}

Map groupStates = new HashMap();
long unmuteCooldownMs = 60000L;
volatile boolean pluginStopped = false;

class ModerationJob implements Runnable {
    GroupState group;
    TimerTask task;
    long periodMs;
    Runnable next;
    public void run() { runModerationJob(this); }
}

Map moderationJobs = new HashMap();
ThreadFactory moderationThreads = new ThreadFactory() {
    public Thread newThread(Runnable runnable) {
        Thread thread = new Thread(runnable, "Regent-DREX-moderation");
        thread.setDaemon(true);
        return thread;
    }
};
ScheduledThreadPoolExecutor moderationClock = new ScheduledThreadPoolExecutor(6, moderationThreads);
moderationClock.setKeepAliveTime(30L, TimeUnit.SECONDS);
moderationClock.allowCoreThreadTimeOut(true);

public boolean scheduleModerationTask(GroupState group, TimerTask task, long delayMs, long periodMs) {
    synchronized (moderationJobs) {
        if (pluginStopped) return false;
        ModerationJob job = new ModerationJob();
        job.group = group;
        job.task = task;
        job.periodMs = periodMs;
        moderationJobs.put(task, job);
        job.next = moderationClock.schedule((Runnable) job, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
        return true;
    }
}

public void runModerationJob(ModerationJob job) {
    GroupState group = job.group;
    synchronized (moderationJobs) {
        if (pluginStopped || moderationJobs.get(job.task) != job) return;
        // 即使本群的多个 QQ 查询一直没有返回，也给别群留下执行线程。
        if (group.runningModerationJobs >= 2) {
            job.next = null;
            group.waitingModerationJobs.add(job);
            return;
        }
        group.runningModerationJobs++;
    }
    try {
        job.task.run();
    } catch (Exception e) {
        log("群管定时任务异常 " + e);
    } finally {
        synchronized (moderationJobs) {
            group.runningModerationJobs--;
            if (moderationJobs.get(job.task) == job) {
                if (job.periodMs > 0L && !pluginStopped) {
                    job.next = moderationClock.schedule((Runnable) job, job.periodMs, TimeUnit.MILLISECONDS);
                } else moderationJobs.remove(job.task);
            }
            if (!pluginStopped && !group.waitingModerationJobs.isEmpty()) {
                ModerationJob waiting = (ModerationJob) group.waitingModerationJobs.remove();
                waiting.next = moderationClock.schedule((Runnable) waiting, 0L, TimeUnit.MILLISECONDS);
            }
        }
    }
}

public void cancelModerationTask(TimerTask task) {
    if (task == null) return;
    synchronized (moderationJobs) {
        ModerationJob job = (ModerationJob) moderationJobs.remove(task);
        if (job != null) {
            if (job.next != null) moderationClock.remove(job.next);
            else job.group.waitingModerationJobs.remove(job);
        }
        task.cancel();
    }
}

public GroupState getGroupState(String groupId) {
    synchronized (groupStates) {
        GroupState state = (GroupState) groupStates.get(groupId);
        if (state == null) {
            state = new GroupState();
            groupStates.put(groupId, state);
        }
        return state;
    }
}

// ==================== 指令处理器 ====================
interface CommandHandler {
    void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply);
}

Map commandHandlers = new HashMap();

{
    // ========== /mute ==========
    commandHandlers.put("mute", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("mute.perm_denied")); return;
            }

            // /mute all
            if ("all".equals(args.subCommand)) {
                try {
                    shutUpAll(groupId, true);
                    sendReplyFeedback(groupId, reply, tx("mute.all_submitted", new TextVars().put("operator", operatorUin)));
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("mute.all_failed", new TextVars().put("error", e.getMessage())));
                }
                return;
            }

            // /mute list
            if ("list".equals(args.subCommand)) {
                showMuteList(groupId, reply);
                return;
            }

            // /mute @user <time> [reason]
            if (args.targets.isEmpty() || args.timeSeconds <= 0) {
                sendReplyFeedback(groupId, reply, tx("mute.usage", new TextVars().put("cmd", cmd("mute"))));
                return;
            }

            if (args.timeSeconds > 2592000) {
                sendReplyFeedback(groupId, reply, tx("mute.time_too_long")); return;
            }

            for (Object targetObj : args.targets) {
                String target = (String) targetObj;

                if (pluginStopped || !isSessionEnabled(groupId)) return;
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, reply, tx("mute.cannot_host"));
                    else sendReplyFeedback(groupId, reply, tx("mute.cannot_delegate", new TextVars().put("targetName", getMemberDisplayName(groupId, target)).put("target", target)));
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, tx("mute.perm_denied")); continue;
                }

                try {
                    shutUp(groupId, target, args.timeSeconds);
                    String fb = tx("mute.success", new TextVars()
                        .put("targetName", getMemberDisplayName(groupId, target))
                        .put("target", target)
                        .put("time", args.timeStr)
                        .put("reasonPart", optReasonPart(args.reason))
                        .put("operator", operatorUin));
                    sendReplyFeedback(groupId, reply, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("mute.failed", new TextVars().put("error", e.getMessage())));
                }
            }
        }
    });

    // ========== /unmute ==========
    commandHandlers.put("unmute", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("unmute.perm_denied")); return;
            }

            // /unmute all
            if ("all".equals(args.subCommand)) {
                try {
                    shutUpAll(groupId, false);
                    sendReplyFeedback(groupId, reply, tx("unmute.all_submitted", new TextVars().put("operator", operatorUin)));
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("unmute.all_failed", new TextVars().put("error", e.getMessage())));
                }
                return;
            }

            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("unmute.usage", new TextVars().put("cmd", cmd("unmute"))));
                return;
            }

            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                if (pluginStopped || !isSessionEnabled(groupId) || !isOwnerOrDelegate(groupId, operatorUin)) return;
                try {
                    shutUp(groupId, target, 0);
                    sendReplyFeedback(groupId, reply, tx("unmute.success", new TextVars()
                        .put("targetName", getMemberDisplayName(groupId, target))
                        .put("target", target)
                        .put("operator", operatorUin)));
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("unmute.failed", new TextVars().put("error", e.getMessage())));
                }
            }
        }
    });

    // ========== /kick ==========
    commandHandlers.put("kick", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("kick.perm_denied")); return;
            }

            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("kick.usage", new TextVars().put("cmd", cmd("kick")))); return;
            }

            for (Object targetObj : args.targets) {
                String target = (String) targetObj;

                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, reply, tx("kick.cannot_host"));
                    else sendReplyFeedback(groupId, reply, tx("kick.cannot_delegate", new TextVars().put("targetName", getMemberDisplayName(groupId, target)).put("target", target)));
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, tx("kick.perm_denied")); continue;
                }

                try {
                    removeGroupMember(groupId, target, false, operatorUin);
                    String fb = tx("kick.success", new TextVars()
                        .put("targetName", getMemberDisplayName(groupId, target))
                        .put("target", target)
                        .put("reasonPart", optReasonPart(args.reason))
                        .put("operator", operatorUin));
                    sendReplyFeedback(groupId, reply, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("kick.failed", new TextVars().put("error", e.getMessage())));
                }
            }
        }
    });

    // ========== /ban (踢黑) ==========
    commandHandlers.put("ban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("ban.perm_denied")); return;
            }

            // /ban list
            if ("list".equals(args.subCommand)) {
                // /ban list rm @user|QQ
                if ("rm".equals(args.subCommand2)) {
                    if (args.targets.isEmpty()) {
                        sendReplyFeedback(groupId, reply, tx("ban.list_rm_usage", new TextVars().put("cmd", cmd("ban"))));
                        return;
                    }
                    for (Object targetObj : args.targets) {
                        if (pluginStopped || !isSessionEnabled(groupId)) return;
                        String target = (String) targetObj;
                        String targetName = getMemberDisplayName(groupId, target);
                        TextVars tv = new TextVars().put("targetName", targetName).put("target", target).put("operator", operatorUin);
                        try {
                            if (!containsLine(getBanFile(groupId), target)) {
                                sendReplyFeedback(groupId, reply, tx("ban.list_rm_not_found", tv));
                                continue;
                            }
                            if (removeGroupBan(groupId, target)) {
                                log("解除本群黑名单 群=" + groupId + " 目标=" + target + " 执行人=" + operatorUin);
                                sendReplyFeedback(groupId, reply, tx("ban.list_rm_success", tv));
                            } else {
                                sendReplyFeedback(groupId, reply, tx("ban.list_rm_failed", new TextVars().put("error", tx("ban.list_save_failed"))));
                            }
                        } catch (Exception e) {
                            sendReplyFeedback(groupId, reply, tx("ban.list_rm_failed", new TextVars().put("error", e.getMessage())));
                        }
                    }
                    return;
                }
                File f = getBanFile(groupId);
                ArrayList list = readLines(f);
                if (list.isEmpty()) {
                    sendReplyFeedback(groupId, reply, tx("ban.list_empty")); return;
                }
                StringBuilder sb = new StringBuilder(tx("ban.list_header", new TextVars().put("count", list.size())));
                sb.append("\n");
                for (int i = 0; i < list.size(); i++) {
                    String u = (String) list.get(i);
                    if (u == null) continue;
                    sb.append(tx("ban.list_item", new TextVars()
                        .put("index", i + 1)
                        .put("name", getMemberDisplayName(groupId, u))
                        .put("uin", u))).append("\n");
                }
                sb.append(tx("ban.list_footer", new TextVars().put("cmd", cmd("ban"))));
                sendReplyFeedback(groupId, reply, sb.toString().trim());
                return;
            }

            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("ban.usage", new TextVars().put("cmd", cmd("ban")))); return;
            }

            for (Object targetObj : args.targets) {
                String target = (String) targetObj;

                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, reply, tx("ban.cannot_host"));
                    else sendReplyFeedback(groupId, reply, tx("ban.cannot_delegate", new TextVars().put("targetName", getMemberDisplayName(groupId, target)).put("target", target)));
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, tx("ban.perm_denied")); continue;
                }

                try {
                    removeGroupMember(groupId, target, true, operatorUin);
                    addUniqueLine(getBanFile(groupId), target);
                    String fb = tx("ban.success", new TextVars()
                        .put("targetName", getMemberDisplayName(groupId, target))
                        .put("target", target)
                        .put("reasonPart", optReasonPart(args.reason))
                        .put("operator", operatorUin));
                    sendReplyFeedback(groupId, reply, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("ban.failed", new TextVars().put("error", e.getMessage())));
                }
            }
        }
    });

    // ========== /admin ==========
    commandHandlers.put("admin", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("admin.owner_only")); return;
            }

            // /admin list
            if ("list".equals(args.subCommand)) {
                File f = getDelegateFile();
                ArrayList list = readLines(f);
                if (list.isEmpty()) {
                    sendReplyFeedback(groupId, reply, tx("admin.list_empty")); return;
                }
                StringBuilder sb = new StringBuilder(tx("admin.list_header", new TextVars().put("count", list.size())));
                sb.append("\n");
                for (int i = 0; i < list.size(); i++) {
                    String u = (String) list.get(i);
                    if (u == null) continue;
                    sb.append(tx("admin.list_item", new TextVars()
                        .put("index", i + 1)
                        .put("name", getMemberDisplayName(groupId, u))
                        .put("uin", u))).append("\n");
                }
                sendReplyFeedback(groupId, reply, sb.toString().trim());
                return;
            }

            // /admin clear
            if ("clear".equals(args.subCommand)) {
                overwriteLines(getDelegateFile(), new ArrayList());
                sendReplyFeedback(groupId, reply, tx("admin.cleared", new TextVars().put("operator", operatorUin)));
                return;
            }

            // /admin add 或 /admin rm
            if (args.subCommand == null || (!"add".equals(args.subCommand) && !"rm".equals(args.subCommand))) {
                sendReplyFeedback(groupId, reply, tx("admin.usage", new TextVars().put("cmd", cmd("admin"))));
                return;
            }

            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("admin.usage_target", new TextVars()
                    .put("cmd", cmd("admin")).put("sub", args.subCommand)));
                return;
            }

            File f = getDelegateFile();
            for (Object targetObj : args.targets) {
                if (pluginStopped || !isSessionEnabled(groupId)) return;
                String target = (String) targetObj;
                if (isOwner(target)) {
                    sendReplyFeedback(groupId, reply, tx("admin.cannot_host")); continue;
                }

                if ("add".equals(args.subCommand)) {
                    if (addUniqueLine(f, target)) {
                        sendReplyFeedback(groupId, reply, tx("admin.added", new TextVars()
                            .put("targetName", getMemberDisplayName(groupId, target))
                            .put("target", target)
                            .put("operator", operatorUin)));
                        sweepDelegateFromEnabledGroups(target);
                    } else if (containsLine(f, target)) {
                        sendReplyFeedback(groupId, reply, tx("admin.already", new TextVars()
                            .put("targetName", getMemberDisplayName(groupId, target))
                            .put("target", target)));
                    } else {
                        sendReplyFeedback(groupId, reply, tx("admin.save_failed"));
                    }
                } else if ("rm".equals(args.subCommand)) {
                    if (containsLine(f, target)) {
                        removeLine(f, target);
                        sendReplyFeedback(groupId, reply, tx("admin.removed", new TextVars()
                            .put("targetName", getMemberDisplayName(groupId, target))
                            .put("target", target)
                            .put("operator", operatorUin)));
                    } else {
                        sendReplyFeedback(groupId, reply, tx("admin.not_delegate", new TextVars()
                            .put("targetName", getMemberDisplayName(groupId, target))
                            .put("target", target)));
                    }
                }
            }
        }
    });

    // ========== /alliance ==========
    commandHandlers.put("alliance", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("alliance.owner_only")); return;
            }

            if ("add".equals(args.subCommand)) {
                addAllianceGroup(groupId);
                sendReplyFeedback(groupId, reply, tx("alliance.added", new TextVars().put("group", groupId).put("operator", operatorUin)));
            } else if ("rm".equals(args.subCommand)) {
                removeAllianceGroup(groupId);
                sendReplyFeedback(groupId, reply, tx("alliance.removed", new TextVars().put("group", groupId).put("operator", operatorUin)));
            } else {
                sendReplyFeedback(groupId, reply, tx("alliance.usage", new TextVars().put("cmd", cmd("alliance"))));
            }
        }
    });

    // ========== /fban ==========
    commandHandlers.put("fban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("fban.perm_denied")); return;
            }

            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("fban.usage", new TextVars().put("cmd", cmd("fban")))); return;
            }

            String target = (String) args.targets.get(0);

            if (isProtected(groupId, target, operatorUin)) {
                if (isOwner(target)) sendReplyFeedback(groupId, reply, tx("fban.cannot_host"));
                else sendReplyFeedback(groupId, reply, tx("fban.cannot_delegate", new TextVars().put("targetName", getMemberDisplayName(groupId, target)).put("target", target)));
                return;
            }
            if (!canOperate(groupId, operatorUin, target)) {
                sendReplyFeedback(groupId, reply, tx("fban.perm_denied")); return;
            }
            if (isFbanUser(target)) {
                sendReplyFeedback(groupId, reply, tx("fban.already")); return;
            }

            // 踢出当前群
            try {
                removeGroupMember(groupId, target, true, operatorUin);
            } catch (Exception e) {
                sendReplyFeedback(groupId, reply, tx("fban.failed", new TextVars().put("error", e.getMessage())));
                return;
            }

            // 记录封禁
            addFbanUser(target, args.reason);

            applyAllianceBan(groupId, target);
            String fb = tx("fban.success", new TextVars()
                .put("targetName", getMemberDisplayName(groupId, target))
                .put("target", target)
                .put("reasonPart", optReasonPart(args.reason))
                .put("operator", operatorUin));
            sendReplyFeedback(groupId, reply, fb);
        }
    });

    // ========== /unfban ==========
    commandHandlers.put("unfban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("unfban.perm_denied")); return;
            }

            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("unfban.usage", new TextVars().put("cmd", cmd("unfban")))); return;
            }

            String target = (String) args.targets.get(0);

            if (!isFbanUser(target)) {
                sendReplyFeedback(groupId, reply, tx("unfban.not_found")); return;
            }
            if (!canOperate(groupId, operatorUin, target)) {
                sendReplyFeedback(groupId, reply, tx("unfban.perm_denied")); return;
            }

            removeFbanUser(target);
            String fb = tx("unfban.success", new TextVars()
                .put("targetName", getMemberDisplayName(groupId, target))
                .put("target", target)
                .put("reasonPart", optReasonPart(args.reason))
                .put("operator", operatorUin));
            sendReplyFeedback(groupId, reply, fb);
        }
    });

    // ========== /set ==========
    commandHandlers.put("set", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("set.perm_denied")); return;
            }

            if (args.subCommand == null || args.subCommand.isEmpty() || args.value == null || args.value.isEmpty()) {
                sendReplyFeedback(groupId, reply, tx("set.usage", new TextVars().put("cmd", cmd("set"))));
                return;
            }

            String key = args.subCommand;
            String value = args.value;

            if ("mutetime".equals(key)) {
                try {
                    int seconds = Integer.parseInt(value);
                    if (seconds <= 0 || seconds > 2592000) {
                        sendReplyFeedback(groupId, reply, tx("set.mutetime_range")); return;
                    }
                    setGlobalConfig("default_mute_time", String.valueOf(seconds));
                    sendReplyFeedback(groupId, reply, tx("set.mutetime_done", new TextVars()
                        .put("time", formatTime(seconds)).put("operator", operatorUin)));
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("set.mutetime_usage", new TextVars().put("cmd", cmd("set"))));
                }
            } else if ("mutescan".equals(key) || "banscan".equals(key)) {
                try {
                    int seconds = Integer.parseInt(value);
                    if (seconds < 10 || seconds > 3600) {
                        sendReplyFeedback(groupId, reply, tx("set.scan_range")); return;
                    }
                    if ("mutescan".equals(key)) {
                        setGlobalConfig("delegate_mute_scan_interval", String.valueOf(seconds));
                        sendReplyFeedback(groupId, reply, tx("set.mutescan_done", new TextVars()
                            .put("seconds", seconds).put("operator", operatorUin)));
                    } else {
                        setGlobalConfig("delegate_ban_scan_interval", String.valueOf(seconds));
                        sendReplyFeedback(groupId, reply, tx("set.banscan_done", new TextVars()
                            .put("seconds", seconds).put("operator", operatorUin)));
                    }
                    restartDelegateScans();
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, tx("set.scan_usage", new TextVars()
                        .put("cmd", cmd("set")).put("key", key)));
                }
            } else {
                sendReplyFeedback(groupId, reply, tx("set.unknown", new TextVars().put("key", key)));
            }
        }
    });

    // ========== /status ==========
    commandHandlers.put("status", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("common.perm_denied")); return;
            }

            String defaultMuteTime = getGlobalConfig("default_mute_time", "2592000");
            String muteTimeText;
            try { muteTimeText = formatTime(Integer.parseInt(defaultMuteTime)); }
            catch (Exception e) { muteTimeText = defaultMuteTime; }

            String fb = tx("status.report", new TextVars()
                .put("muteonat", isEnabled(groupId, "muteonat") ? tx("status.on") : tx("status.off"))
                .put("autoban", isEnabled(groupId, "autoban") ? tx("status.on") : tx("status.off"))
                .put("selftitle", isEnabled(groupId, "selftitle") ? tx("status.on") : tx("status.off"))
                .put("unmutedelegate", isEnabled(groupId, "unmutedelegate") ? tx("status.on") : tx("status.off"))
                .put("unbandelegate", isEnabled(groupId, "unbandelegate") ? tx("status.on") : tx("status.off"))
                .put("vote", isEnabled(groupId, "vote") ? tx("status.on") : tx("status.off"))
                .put("voterecall", isEnabled(groupId, "voterecall") ? tx("status.on") : tx("status.off"))
                .put("alliance", isAllianceGroup(groupId) ? tx("status.yes") : tx("status.no"))
                .put("muteTime", muteTimeText)
                .put("muteScan", getScanIntervalSeconds("delegate_mute_scan_interval"))
                .put("banScan", getScanIntervalSeconds("delegate_ban_scan_interval")));
            sendReplyFeedback(groupId, reply, fb);
        }
    });

    // ========== /on ==========
    commandHandlers.put("on", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) return;
            sendReplyFeedback(groupId, reply, changeSessionEnabled(groupId, true, operatorUin));
        }
    });

    // ========== /off ==========
    commandHandlers.put("off", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) return;
            sendReplyFeedback(groupId, reply, changeSessionEnabled(groupId, false, operatorUin));
        }
    });

    // ========== /vote ==========
    commandHandlers.put("vote", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            handleVote(groupId, operatorUin, args, reply);
        }
    });

    // ========== /help ==========
    commandHandlers.put("help", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (reply.local != null) {
                sendReplyFeedback(groupId, reply, tx("help.local_only", new TextVars().put("cmd", cmd("help"))));
                return;
            }
            File image = new File(pluginPath, "help.png");
            if (!image.isFile() || !image.canRead() || image.length() == 0) {
                log("无法读取指令图 " + image.getAbsolutePath());
                sendReplyFeedback(groupId, reply, tx("help.image_missing"));
                return;
            }
            try {
                sendPic(groupId, image.getAbsolutePath(), 2);
            } catch (Exception e) {
                log("发送指令图失败 群=" + groupId + " " + e);
                sendReplyFeedback(groupId, reply, tx("help.image_failed"));
            }
        }
    });

    // ========== /recall ==========
    commandHandlers.put("recall", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("common.perm_denied")); return;
            }
            int max = getRecallMax();
            if (args.hasCount) {
                if (args.count < 1 || args.count > max) {
                    sendReplyFeedback(groupId, reply, tx("recall.count_range", new TextVars().put("max", max)));
                    return;
                }
                if (args.targets.isEmpty()) {
                    sendReplyFeedback(groupId, reply, tx("recall.usage", new TextVars().put("cmd", cmd("recall"))));
                    return;
                }
                String target = (String) args.targets.get(0);
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, tx("recall.quote_protected"));
                    return;
                }
                startBulkRecall(groupId, target, args.count, reply);
                return;
            }
            if (reply.hasQuote) {
                if (reply.quoteSenderUin != null && !reply.quoteSenderUin.isEmpty()
                        && !reply.quoteSenderUin.equals(myUin)
                        && !canOperate(groupId, operatorUin, reply.quoteSenderUin)) {
                    sendReplyFeedback(groupId, reply, tx("recall.quote_protected"));
                    return;
                }
                recallQuoted(groupId, reply);
                return;
            }
            sendReplyFeedback(groupId, reply, tx("recall.usage", new TextVars().put("cmd", cmd("recall"))));
        }
    });

    // ========== /reload ==========
    commandHandlers.put("reload", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, reply, tx("common.owner_only")); return;
            }
            String err = loadMessagesConfig(true);
            if (err == null) sendReplyFeedback(groupId, reply, tx("reload.ok"));
            else sendReplyFeedback(groupId, reply, tx("reload.failed", new TextVars().put("error", err)));
        }
    });
}

// ==================== 投票系统 ====================
public int getVoteRequired() {
    try { return Integer.parseInt(getGlobalConfig("vote_count", "3")); } catch (Exception e) { return 3; }
}

public int getVoteTimeout() {
    try { return Integer.parseInt(getGlobalConfig("vote_timeout", "60")); } catch (Exception e) { return 60; }
}

public String formatYesVoters(VoteSession v, String groupId) {
    StringBuilder sb = new StringBuilder();
    int i = 0;
    for (Object uin : v.yesVoters) {
        if (i > 0) sb.append(" ");
        sb.append("[atUin=" + uin + "]");
        i++;
    }
    return sb.toString();
}

public String voteTypeName(String type) {
    return voteTypeLabel(type);
}

// 调用方持有本群的状态锁；关闭投票时也要废弃仍在查询成员资料的提案。
public void clearVote(GroupState state) {
    state.voteRevision++;
    if (state.vote != null) {
        cancelModerationTask(state.vote.timeoutTask);
        state.vote = null;
    }
}

public boolean votingEnabled(String groupId) {
    return !pluginStopped && isSessionEnabled(groupId) && isEnabled(groupId, "vote");
}

public void deliverVoteProgress(String groupId, String text, CommandReply reply) {
    if (voteRecallEnabled(groupId)) {
        queueVoteStatus(groupId, text, false);
    } else if (reply != null) {
        sendReplyFeedback(groupId, reply, text);
    } else {
        sendFeedback(groupId, text);
    }
}

public void deliverVoteFinal(String groupId, String text, CommandReply reply) {
    if (voteRecallEnabled(groupId)) {
        queueVoteStatus(groupId, text, true);
    } else if (reply != null) {
        sendReplyFeedback(groupId, reply, text);
    } else {
        sendFeedback(groupId, text);
    }
}

public String voteTimeoutText(VoteSession v) {
    return tx("vote.timeout", new TextVars()
        .put("votes", v.yesVoters.size())
        .put("required", v.required)
        .put("targetName", v.targetName)
        .put("target", v.targetUin));
}

public void expireVote(VoteSession expected) {
    if (pluginStopped) return;
    GroupState state = getGroupState(expected.groupId);
    synchronized (state) {
        if (pluginStopped || state.vote != expected) return;
        clearVote(state);
        if (!votingEnabled(expected.groupId)) return;
    }
    deliverVoteFinal(expected.groupId, voteTimeoutText(expected), null);
}

// 生成状态回执时在锁内读取票数和投票人，以免并发 /yes 改变结果。
public String voteStatusText(VoteSession v) {
    long remaining = Math.max(0L, v.deadline - System.currentTimeMillis() + 999L) / 1000L;
    return tx("vote.status", new TextVars()
        .put("typeName", voteTypeName(v.type))
        .put("operator", v.initiatorUin)
        .put("operatorName", v.initiatorName)
        .put("targetName", v.targetName)
        .put("target", v.targetUin)
        .put("votes", v.yesVoters.size())
        .put("required", v.required)
        .put("voters", formatYesVoters(v, v.groupId))
        .put("remaining", remaining));
}

public void handleVote(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
    GroupState state = getGroupState(groupId);
    String type = args.subCommand;
    VoteSession expired = null;
    VoteSession current;
    String result = null;
    boolean replaceResult = false;
    long revision;
    synchronized (state) {
        if (!votingEnabled(groupId)) return;
        current = state.vote;
        if (current != null && System.currentTimeMillis() >= current.deadline) {
            expired = current;
            clearVote(state);
            current = null;
        }
        if ("cancel".equals(type) || "status".equals(type)) {
            if (current == null) result = tx("vote.not_found");
            else if ("status".equals(type)) result = voteStatusText(current);
            else if (!operatorUin.equals(current.initiatorUin) && !isOwnerOrDelegate(groupId, operatorUin)) {
                result = tx("vote.cancel_perm");
            } else {
                clearVote(state);
                result = tx("vote.cancelled", new TextVars().put("operator", operatorUin));
                replaceResult = voteRecallEnabled(groupId);
            }
        }
        revision = state.voteRevision;
    }
    if (expired != null) deliverVoteFinal(groupId, voteTimeoutText(expired), null);
    if (result != null) {
        if (replaceResult) queueVoteStatus(groupId, result, true);
        else sendReplyFeedback(groupId, reply, result);
        return;
    }

    if (!("kick".equals(type) || "ban".equals(type) || "fban".equals(type) || "mute".equals(type))
            || args.targets.isEmpty()) {
        sendReplyFeedback(groupId, reply, tx("vote.usage", new TextVars().put("cmd", cmd("vote"))));
        return;
    }
    String target = (String) args.targets.get(0);
    if (isProtected(groupId, target, operatorUin)) {
        sendReplyFeedback(groupId, reply, tx("vote.protected")); return;
    }
    if ("mute".equals(type) && (args.timeSeconds <= 0 || args.timeSeconds > 2592000)) {
        sendReplyFeedback(groupId, reply, tx("vote.mute_usage", new TextVars().put("cmd", cmd("vote"))));
        return;
    }
    if (current != null) {
        sendReplyFeedback(groupId, reply, tx("vote.busy")); return;
    }

    if (!"mute".equals(type)) {
        String reason = removalBlockReason(groupId, target);
        if (reason != null) {
            sendReplyFeedback(groupId, reply, tx("vote.start_failed", new TextVars().put("reason", reason)));
            return;
        }
    }

    final VoteSession v = new VoteSession();
    v.groupId = groupId;
    v.type = type;
    v.targetUin = target;
    v.targetName = getMemberDisplayName(groupId, target);
    v.reason = args.reason;
    v.timeStr = args.timeStr;
    v.timeSeconds = args.timeSeconds;
    v.initiatorUin = operatorUin;
    v.initiatorName = getMemberDisplayName(groupId, operatorUin);
    v.yesVoters.add(operatorUin);
    v.required = getVoteRequired();
    int timeout = getVoteTimeout();
    v.timeoutTask = new TimerTask() {
        public void run() { expireVote(v); }
    };
    synchronized (state) {
        if (!votingEnabled(groupId)) return;
        if (state.vote != null) result = tx("vote.busy");
        else if (state.voteRevision != revision) result = tx("vote.state_changed");
        else if (isProtected(groupId, target, operatorUin)) result = tx("vote.protected");
        else {
            v.deadline = System.currentTimeMillis() + timeout * 1000L;
            if (!scheduleModerationTask(state, v.timeoutTask, timeout * 1000L, 0L)) return;
            state.vote = v;
            state.voteRevision++;
            // 新一轮投票不复用上一轮投票的结果消息
            state.voteStatusMsgId = 0L;
            state.voteStatusRev++;
            state.voteStatusDirty = false;
            state.voteStatusPendingText = null;
            state.voteStatusPendingFinal = false;
        }
    }
    if (result != null) {
        sendReplyFeedback(groupId, reply, result);
        return;
    }

    String extra = "";
    if ("mute".equals(type)) extra += tx("vote.extra_time", new TextVars().put("time", v.timeStr));
    if (v.reason != null && !v.reason.isEmpty()) extra += tx("vote.extra_reason", new TextVars().put("reason", v.reason));
    String fb = tx("vote.start", new TextVars()
        .put("operator", operatorUin)
        .put("typeName", voteTypeName(type))
        .put("targetName", v.targetName)
        .put("target", target)
        .put("extra", extra)
        .put("yesCmd", cmd("yes"))
        .put("required", v.required)
        .put("timeout", timeout));
    deliverVoteProgress(groupId, fb, reply);
}

public void handleVoteYes(String groupId, String senderUin) {
    GroupState state = getGroupState(groupId);
    VoteSession v;
    String feedback = null;
    boolean timedOut = false;
    synchronized (state) {
        if (!votingEnabled(groupId)) return;
        v = state.vote;
        if (v == null) return;
        if (System.currentTimeMillis() >= v.deadline) {
            clearVote(state);
            feedback = voteTimeoutText(v);
            timedOut = true;
        } else {
            if (senderUin.equals(v.targetUin) || !v.yesVoters.add(senderUin)) return;
            int current = v.yesVoters.size();
            if (current >= v.required) clearVote(state);
            else feedback = tx("vote.progress", new TextVars()
                .put("votes", current)
                .put("required", v.required)
                .put("voters", formatYesVoters(v, groupId)));
        }
    }
    if (feedback != null) {
        if (timedOut) deliverVoteFinal(groupId, feedback, null);
        else deliverVoteProgress(groupId, feedback, null);
    } else if (isProtected(groupId, v.targetUin, v.initiatorUin)) {
        deliverVoteFinal(groupId, tx("vote.ended_protected"), null);
    } else if (votingEnabled(groupId)) {
        executeVoteAction(v, groupId);
    }
}

public void executeVoteAction(VoteSession v, String groupId) {
    String detail = "";
    String reasonPart = optReasonPart(v.reason);
    try {
        if ("mute".equals(v.type)) {
            shutUp(groupId, v.targetUin, v.timeSeconds);
            detail = tx("vote.result.mute", new TextVars()
                .put("targetName", v.targetName).put("target", v.targetUin)
                .put("time", v.timeStr).put("reasonPart", reasonPart));
        } else if ("kick".equals(v.type)) {
            removeGroupMember(groupId, v.targetUin, false, (String) null);
            detail = tx("vote.result.kick", new TextVars()
                .put("targetName", v.targetName).put("target", v.targetUin).put("reasonPart", reasonPart));
        } else if ("ban".equals(v.type)) {
            removeGroupMember(groupId, v.targetUin, true, (String) null);
            addUniqueLine(getBanFile(groupId), v.targetUin);
            detail = tx("vote.result.ban", new TextVars()
                .put("targetName", v.targetName).put("target", v.targetUin).put("reasonPart", reasonPart));
        } else if ("fban".equals(v.type)) {
            removeGroupMember(groupId, v.targetUin, true, (String) null);
            addFbanUser(v.targetUin, v.reason);
            applyAllianceBan(groupId, v.targetUin);
            detail = tx("vote.result.fban", new TextVars()
                .put("targetName", v.targetName).put("target", v.targetUin).put("reasonPart", reasonPart));
        }
        String text = tx("vote.passed", new TextVars()
            .put("detail", detail)
            .put("votes", v.yesVoters.size())
            .put("required", v.required)
            .put("voters", formatYesVoters(v, groupId)));
        deliverVoteFinal(groupId, text, null);
    } catch (Exception e) {
        deliverVoteFinal(groupId, tx("vote.result_failed", new TextVars().put("error", e.getMessage())), null);
    }
}

// ==================== 显示禁言列表 ====================
public void showMuteList(String groupId, CommandReply reply) {
    try {
        List list = getProhibitList(groupId);
        if (list == null) {
            sendReplyFeedback(groupId, reply, tx("mutelist.unavailable")); return;
        }
        if (list.isEmpty()) {
            sendReplyFeedback(groupId, reply, tx("mutelist.empty")); return;
        }
        ArrayList safeList = new ArrayList(list);
        StringBuilder sb = new StringBuilder(tx("mutelist.header", new TextVars().put("count", safeList.size())));
        sb.append("\n");
        for (int i = 0; i < safeList.size(); i++) {
            Object item = safeList.get(i);
            try {
                String uin = item.user;
                String name = item.userName;
                if (uin != null) {
                    sb.append(tx("mutelist.item", new TextVars()
                        .put("index", i + 1)
                        .put("name", name != null ? name : uin)
                        .put("uin", uin))).append("\n");
                }
            } catch (Exception e) { }
        }
        sb.append(tx("mutelist.footer"));
        sendReplyFeedback(groupId, reply, sb.toString().trim());
    } catch (Exception e) {
        sendReplyFeedback(groupId, reply, tx("mutelist.failed", new TextVars().put("error", e.getMessage())));
    }
}

// quitGroup 到达时 QQ 可能已移除成员，提前记录已确认的禁言及其截止时间。
public Map readMutedMembers(String groupId) {
    try {
        List list = getProhibitList(groupId);
        if (list == null) return null;
        long now = System.currentTimeMillis();
        Map active = new HashMap();
        for (Object item : list) {
            if (item == null) continue;
            String uin = item.user;
            long remaining = item.time;
            if (uin != null && !uin.isEmpty() && !"0".equals(uin) && remaining > 0) active.put(uin, now + remaining * 1000L);
        }
        return active;
    } catch (Exception e) {
        log("getProhibitListError: " + e);
        return null;
    }
}

public void cancelDelegateUnmute(GroupState group, String userUin) {
    group.muteRevision++;
    PendingUnmute pending = (PendingUnmute) group.pendingUnmutes.remove(userUin);
    if (pending != null) cancelModerationTask(pending.check);
    group.unmuteRetryAfter.remove(userUin);
}

public void cancelDelegateBanScan(GroupState group) {
    if (group.delegateBanScan != null) {
        cancelModerationTask(group.delegateBanScan);
        group.delegateBanScan = null;
    }
}

public void cancelGroupUnmutes(GroupState group) {
    if (group.delegateMuteScan != null) {
        cancelModerationTask(group.delegateMuteScan);
        group.delegateMuteScan = null;
    }
    cancelDelegateBanScan(group);
    for (Object uin : new ArrayList(group.pendingUnmutes.keySet())) {
        cancelDelegateUnmute(group, (String) uin);
    }
    group.unmuteRetryAfter.clear();
    group.lastChatUnmuteScan = 0L;
}

// ==================== 代管黑名单自动解除 ====================
public boolean removeGroupBan(String groupId, String target) {
    File f = getBanFile(groupId);
    if (!containsLine(f, target)) return false;
    removeLine(f, target);
    return !containsLine(f, target);
}

public int sweepDelegateBanList(String groupId) {
    if (pluginStopped || !isSessionEnabled(groupId) || !isEnabled(groupId, "unbandelegate")) return 0;
    ArrayList delegates = readLines(getDelegateFile());
    if (delegates.isEmpty()) return 0;
    int removed = 0;
    File banFile = getBanFile(groupId);
    for (int i = 0; i < delegates.size(); i++) {
        String uin = String.valueOf(delegates.get(i));
        if (uin.isEmpty()) continue;
        if (containsLine(banFile, uin)) {
            removeLine(banFile, uin);
            if (!containsLine(banFile, uin)) {
                removed++;
                log("代管黑名单自动解除 群=" + groupId + " 成员=" + uin);
            }
        }
    }
    if ("on".equals(getGlobalConfig("unbandelegate_fban", "on"))) {
        for (int i = 0; i < delegates.size(); i++) {
            String uin = String.valueOf(delegates.get(i));
            if (uin.isEmpty()) continue;
            if (isFbanUser(uin)) {
                removeFbanUser(uin);
                removed++;
                log("代管联盟封禁自动解除 成员=" + uin);
            }
        }
    }
    return removed;
}

public void sweepDelegateFromEnabledGroups(String uin) {
    if (uin == null || uin.isEmpty()) return;
    ArrayList groups = readLines(getEnabledFile());
    for (int i = 0; i < groups.size(); i++) {
        String gid = String.valueOf(groups.get(i));
        if (!isEnabled(gid, "unbandelegate")) continue;
        File bf = getBanFile(gid);
        if (containsLine(bf, uin)) {
            removeLine(bf, uin);
            if (!containsLine(bf, uin)) log("代管黑名单自动解除 群=" + gid + " 成员=" + uin);
        }
        if ("on".equals(getGlobalConfig("unbandelegate_fban", "on")) && isFbanUser(uin)) {
            removeFbanUser(uin);
            log("代管联盟封禁自动解除 成员=" + uin);
        }
    }
}

public void startDelegateBanScan(String groupId, GroupState group) {
    if (pluginStopped || group.delegateBanScan != null) return;
    long interval = getDelegateBanScanIntervalMs();
    TimerTask scan = new TimerTask() {
        public void run() {
            try {
                synchronized (group) {
                    if (pluginStopped || group.delegateBanScan != this) return;
                }
                if (!isSessionEnabled(groupId) || !isEnabled(groupId, "unbandelegate")) return;
                sweepDelegateBanList(groupId);
            } catch (Exception e) { log("代管黑名单扫描异常 群=" + groupId + " " + e); }
        }
    };
    if (scheduleModerationTask(group, scan, interval, interval)) {
        group.delegateBanScan = scan;
    }
}

public void restartDelegateScans() {
    ArrayList groups = readLines(getEnabledFile());
    for (int i = 0; i < groups.size(); i++) {
        String gid = String.valueOf(groups.get(i));
        GroupState st = getGroupState(gid);
        synchronized (st) {
            if (st.delegateMuteScan != null) {
                cancelModerationTask(st.delegateMuteScan);
                st.delegateMuteScan = null;
            }
            cancelDelegateBanScan(st);
            if (isEnabled(gid, "unmutedelegate")) watchDelegateMutes(gid, st);
            if (isEnabled(gid, "unbandelegate")) startDelegateBanScan(gid, st);
        }
    }
}

// 调用方先在群锁内登记请求，释放群锁后再访问 QQ。
public void requestDelegateUnmutes(GroupState group, List requests) {
    for (Object request : requests) requestDelegateUnmute(group, (PendingUnmute) request);
}

public void requestDelegateUnmute(GroupState group, PendingUnmute pending) {
    if (pending == null) return;
    boolean checkRole;
    synchronized (group) {
        if (pluginStopped || group.pendingUnmutes.get(pending.userUin) != pending) return;
        checkRole = pending.checkHostRole;
    }
    String role = checkRole ? getMemberRole(pending.groupId, myUin) : null;
    synchronized (group) {
        if (pluginStopped || group.pendingUnmutes.get(pending.userUin) != pending) return;
        if (!isSessionEnabled(pending.groupId) || !isEnabled(pending.groupId, "unmutedelegate")
                || !isDelegate(pending.groupId, pending.userUin)) {
            cancelDelegateUnmute(group, pending.userUin);
            return;
        }
        if ("MEMBER".equals(role)) {
            cancelDelegateUnmute(group, pending.userUin);
            group.unmuteRetryAfter.put(pending.userUin, System.currentTimeMillis() + unmuteCooldownMs);
            return;
        }
        pending.checkHostRole = false;
        pending.attempts++;
    }

    String error = null;
    try { shutUp(pending.groupId, pending.userUin, 0L); }
    catch (Exception e) { error = e.toString(); }

    synchronized (group) {
        if (pluginStopped || group.pendingUnmutes.get(pending.userUin) != pending) return;
        if (error != null) pending.lastError = error;
        scheduleUnmuteCheck(group, pending);
    }
}

public void scheduleUnmuteCheck(GroupState group, PendingUnmute pending) {
    // shutUp 也可能在返回前就触发解禁回调。
    if (group.pendingUnmutes.get(pending.userUin) != pending) return;
    TimerTask job = new TimerTask() {
        public void run() {
            try {
                long muteUntil;
                synchronized (group) {
                    if (!isCurrentUnmuteCheck(group, pending, this)) return;
                    muteUntil = pending.muteUntil;
                }
                Map active = readMutedMembers(pending.groupId);
                verifyDelegateUnmute(group, pending, this, muteUntil, active);
            } catch (Exception e) {
                synchronized (group) {
                    if (!isCurrentUnmuteCheck(group, pending, this)) return;
                    cancelDelegateUnmute(group, pending.userUin);
                }
                log("自动解禁核对异常 群=" + pending.groupId + " 成员=" + pending.userUin + " " + e);
            }
        }
    };
    long delay = pending.previouslyAbsent ? 3000L : pending.attempts * 1000L;
    if (scheduleModerationTask(group, job, delay, 0L)) pending.check = job;
}

public boolean isCurrentUnmuteCheck(GroupState group, PendingUnmute pending, TimerTask check) {
    return !pluginStopped && group.pendingUnmutes.get(pending.userUin) == pending && pending.check == check;
}

public void verifyDelegateUnmute(GroupState group, PendingUnmute pending, TimerTask check, long muteUntil, Map active) {
    String groupId = pending.groupId;
    String uin = pending.userUin;
    String detail = null;
    synchronized (group) {
        if (!isCurrentUnmuteCheck(group, pending, check)) return;
        if (!isSessionEnabled(groupId) || !isEnabled(groupId, "unmutedelegate") || !isDelegate(groupId, uin)) {
            cancelDelegateUnmute(group, uin);
            return;
        }
        if (pending.muteUntil != muteUntil) {
            scheduleUnmuteCheck(group, pending);
            return;
        }
        if (active != null && !active.containsKey(uin)) {
            // 名单可能晚于禁言事件更新，一次空结果不足以确认已经解禁。
            if (pending.previouslyAbsent || System.currentTimeMillis() >= muteUntil) {
                cancelDelegateUnmute(group, uin);
                if (group.mutedUntil.containsKey(uin)) group.mutedUntil.put(uin, 0L);
            } else {
                pending.previouslyAbsent = true;
                scheduleUnmuteCheck(group, pending);
            }
            return;
        }
        if (pending.attempts >= 3 || (active == null && System.currentTimeMillis() >= muteUntil)) {
            cancelDelegateUnmute(group, uin);
            group.unmuteRetryAfter.put(uin, System.currentTimeMillis() + unmuteCooldownMs);
            String result = active == null ? "无法读取禁言名单" : "QQ 仍列为禁言";
            detail = "自动解禁未确认 群=" + groupId + " 成员=" + uin + " 请求次数=" + pending.attempts + " " + result;
            if (pending.lastError != null) detail += " 接口异常=" + pending.lastError;
        } else {
            pending.previouslyAbsent = false;
            pending.check = null;
        }
    }
    if (detail != null) {
        String role = getMemberRole(groupId, myUin);
        if (role != null) detail += " 宿主群身份=" + role;
        log(detail);
    } else requestDelegateUnmute(group, pending);
}

public PendingUnmute startDelegateUnmute(GroupState group, String groupId, String uin, long muteUntil) {
    group.muteRevision++;
    group.unmuteRetryAfter.remove(uin);
    PendingUnmute pending = (PendingUnmute) group.pendingUnmutes.get(uin);
    // 明确的新禁言事件可以抢先于尚在查询宿主身份的旧补查。
    if (pending != null && !pending.checkHostRole) {
        pending.muteUntil = muteUntil;
        pending.previouslyAbsent = false;
        return null;
    }
    pending = new PendingUnmute();
    pending.groupId = groupId;
    pending.userUin = uin;
    pending.muteUntil = muteUntil;
    group.pendingUnmutes.put(uin, pending);
    return pending;
}

// 只为开启自动解禁的群挂一个补查任务。群聊空闲、未收到禁言回调时也能发现新禁言。
public void watchDelegateMutes(String groupId, GroupState group) {
    if (pluginStopped || group.delegateMuteScan != null) return;
    long interval = getDelegateMuteScanIntervalMs();
    TimerTask scan = new TimerTask() {
        public void run() {
            try {
                long revision;
                synchronized (group) {
                    if (pluginStopped || group.delegateMuteScan != this) return;
                    revision = group.muteRevision;
                }
                // QQ 在后台时读取名单可能耗时；等待期间群消息和禁言事件仍须能执行。
                Map active = readMutedMembers(groupId);
                List requests;
                synchronized (group) {
                    if (pluginStopped || group.delegateMuteScan != this || group.muteRevision != revision) return;
                    if (!isSessionEnabled(groupId) || !isEnabled(groupId, "unmutedelegate")) return;
                    requests = applyMutedMembers(groupId, group, active, true);
                }
                requestDelegateUnmutes(group, requests);
            } catch (Exception e) { log("自动解禁补查异常 群=" + groupId + " " + e); }
        }
    };
    if (scheduleModerationTask(group, scan, interval, interval)) {
        group.delegateMuteScan = scan;
    }
}

// 调用方持有群锁。注册补查后立即返回，QQ 读取由后台任务完成。
public void refreshMutedMembers(String groupId, GroupState group, boolean checkDelegates) {
    if (pluginStopped) return;
    if (checkDelegates) watchDelegateMutes(groupId, group);
    if (!checkDelegates && (group.muteListLoaded || !isEnabled(groupId, "autoban"))) return;
    group.refreshRequested = true;
    if (checkDelegates) group.refreshDelegates = true;
    if (group.refreshRunning) return;
    group.refreshRunning = true;
    TimerTask job = new TimerTask() {
        public void run() {
            try {
                long revision;
                boolean delegates;
                synchronized (group) {
                    if (pluginStopped || !isSessionEnabled(groupId)) return;
                    delegates = group.refreshDelegates && isEnabled(groupId, "unmutedelegate");
                    group.refreshRequested = false;
                    group.refreshDelegates = false;
                    if (!delegates && (group.muteListLoaded || !isEnabled(groupId, "autoban"))) return;
                    revision = group.muteRevision;
                }
                Map active = readMutedMembers(groupId);
                List requests;
                synchronized (group) {
                    if (pluginStopped || !isSessionEnabled(groupId)) return;
                    if (revision != group.muteRevision) {
                        // 已收到更晚的事件。初始化名单仍缺失时重新取一次，避免覆盖刚更新的成员。
                        if (active != null && !group.muteListLoaded && isEnabled(groupId, "autoban")) {
                            group.refreshRequested = true;
                        }
                        return;
                    }
                    requests = applyMutedMembers(groupId, group, active, delegates && isEnabled(groupId, "unmutedelegate"));
                }
                requestDelegateUnmutes(group, requests);
            } catch (Exception e) {
                log("读取群禁言状态失败 群=" + groupId + " " + e);
            } finally {
                synchronized (group) {
                    group.refreshRunning = false;
                    if (group.refreshRequested && !pluginStopped && isSessionEnabled(groupId)) {
                        refreshMutedMembers(groupId, group, group.refreshDelegates && isEnabled(groupId, "unmutedelegate"));
                    }
                }
            }
        }
    };
    if (!scheduleModerationTask(group, job, 0L, 0L)) group.refreshRunning = false;
}

public List applyMutedMembers(String groupId, GroupState state, Map active, boolean checkDelegates) {
    List requests = new ArrayList();
    if (active == null || pluginStopped) return requests;
    state.muteRevision++;
    if (!state.muteListLoaded && isEnabled(groupId, "autoban")) {
        Map known = new HashMap(active);
        known.putAll(state.mutedUntil);  // 名单读取重试时优先采用已收到的事件，包括解禁
        state.mutedUntil = known;
        state.muteListLoaded = true;
    }
    if (checkDelegates) {
        Set delegates = new HashSet(readLines(getDelegateFile()));
        delegates.add(myUin);
        state.unmuteRetryAfter.keySet().retainAll(active.keySet());
        state.unmuteRetryAfter.keySet().retainAll(delegates);
        long now = System.currentTimeMillis();
        for (Object user : delegates) {
            Long until = (Long) active.get(user);
            if (until == null || state.pendingUnmutes.containsKey(user)) continue;
            Long retryAfter = (Long) state.unmuteRetryAfter.get(user);
            if (retryAfter != null && now < retryAfter.longValue()) continue;
            PendingUnmute pending = startDelegateUnmute(state, groupId, (String) user, until.longValue());
            pending.checkHostRole = retryAfter != null;
            requests.add(pending);
        }
    }
    return requests;
}

public void joinGroup(String groupId, String userUin) {
    if (userUin == null || userUin.isEmpty() || "0".equals(userUin)) return;
    GroupState state = getGroupState(groupId);
    try {
        synchronized (state) {
            if (pluginStopped || !isSessionEnabled(groupId)) return;
            cancelDelegateUnmute(state, userUin);
            state.pendingDepartures.remove(userUin);
            state.mutedUntil.remove(userUin);
        }
        if (isDelegate(groupId, userUin) && isEnabled(groupId, "unbandelegate")) {
            removeGroupBan(groupId, userUin);
            if ("on".equals(getGlobalConfig("unbandelegate_fban", "on")) && isFbanUser(userUin)) {
                removeFbanUser(userUin);
                log("代管联盟封禁自动解除 成员=" + userUin);
            }
        }
        removeListedMember(groupId, userUin, true);
    } catch (Exception e) { log("入群处理失败 群=" + groupId + " 成员=" + userUin + " " + e); }
}

public void recordMutedDeparture(String groupId, String userUin, Long until) {
    if (until == null || until.longValue() <= System.currentTimeMillis()) return;
    addUniqueLine(getBanFile(groupId), userUin);
}

public void quitGroup(String groupId, String userUin) {
    if (userUin == null || userUin.isEmpty() || "0".equals(userUin)) return;
    GroupState state = getGroupState(groupId);
    Object departure = new Object();
    try {
        synchronized (state) {
            cancelDelegateUnmute(state, userUin);
            if (pluginStopped || !isSessionEnabled(groupId) || !isEnabled(groupId, "autoban")
                    || isProtected(groupId, userUin, myUin)) return;
            Long known = (Long) state.mutedUntil.get(userUin);
            if (known != null) {
                recordMutedDeparture(groupId, userUin, known);
                return;
            }
            if (state.pendingDepartures.containsKey(userUin)) return;
            state.pendingDepartures.put(userUin, departure);
        }
        // QQ 可能只在退群回调返回前提供名单。等待时释放群锁，让其他群事件继续处理。
        Map current = readMutedMembers(groupId);
        synchronized (state) {
            if (pluginStopped || state.pendingDepartures.get(userUin) != departure
                    || !isSessionEnabled(groupId) || !isEnabled(groupId, "autoban")
                    || isProtected(groupId, userUin, myUin)) return;
            Long until = (Long) state.mutedUntil.get(userUin);
            if (until == null && current != null) until = (Long) current.get(userUin);
            recordMutedDeparture(groupId, userUin, until);
        }
    } catch (Exception e) { log("quitGroupError: " + e); }
    finally {
        synchronized (state) {
            if (state.pendingDepartures.get(userUin) == departure) state.pendingDepartures.remove(userUin);
        }
    }
}

public void shutUpGroup(String groupId, String userUin, long seconds, String operatorUin) {
    if (userUin == null || userUin.isEmpty() || "0".equals(userUin)) return;
    GroupState state = getGroupState(groupId);
    PendingUnmute pending = null;
    try {
        synchronized (state) {
            if (pluginStopped || !isSessionEnabled(groupId)) return;
            state.muteRevision++;
            if (seconds == 0) cancelDelegateUnmute(state, userUin);
            long until = seconds > 0 ? System.currentTimeMillis() + seconds * 1000L : 0L;
            if (isEnabled(groupId, "autoban")) {
                state.mutedUntil.put(userUin, until);
                if (!state.muteListLoaded) refreshMutedMembers(groupId, state, false);
            }
            if (seconds > 0 && isEnabled(groupId, "unmutedelegate") && isDelegate(groupId, userUin)) {
                pending = startDelegateUnmute(state, groupId, userUin, until);
            }
        }
        if (pending != null) requestDelegateUnmute(state, pending);
    } catch (Exception e) { log("shutUpGroupError: " + e); }
}

public void chatInterface(int type, String peerUin, String name) {
    GroupMenu open = activeMenu;
    if (open != null && (type != 2 || !open.groupId.equals(peerUin))) closeGroupMenu(open);
    if (type != 2 || peerUin == null || pluginStopped) return;
    GroupState group = getGroupState(peerUin);
    synchronized (group) {
        long now = System.currentTimeMillis();
        if (!isSessionEnabled(peerUin) || pluginStopped) return;
        if (isEnabled(peerUin, "unmutedelegate") && now - group.lastChatUnmuteScan >= 30000L) {
            group.lastChatUnmuteScan = now;
            group.unmuteRetryAfter.clear();
            refreshMutedMembers(peerUin, group, true);
        }
        if (isEnabled(peerUin, "unbandelegate")) {
            startDelegateBanScan(peerUin, group);
        }
    }
}

// ==================== 主入口 ====================
public void onMsg(Object msg) {
    if (msg == null || msg.type != 2 || msg.msg == null) return;
    ensureMessagesFresh();
    String senderUin = String.valueOf((Object) msg.userUin);
    String groupId = String.valueOf((Object) msg.peerUin);
    if (groupId.isEmpty() || "0".equals(groupId) || "null".equals(groupId)
            || senderUin.isEmpty() || "0".equals(senderUin) || "null".equals(senderUin)) return;
    if (pluginStopped) return;
    if (senderUin.equals(myUin)) {
        if (handleSelfEcho(groupId, msg)) return;
    }
    handleGroupMessage(groupId, senderUin, msg);
}

// 聊天和本机菜单共用同一入口。只有更改群配置或投票状态时才需要群锁。
public void dispatchGroupCommand(String groupId, String senderUin, String text, List atList, Map atMap, CommandReply reply) {
    ensureMessagesFresh();
    CommandArgs args = parseCommand(text, atList, atMap);
    if (args.id == null) return;
    if (!"on".equals(args.id) && !"off".equals(args.id) && !"reload".equals(args.id)
            && !isSessionEnabled(groupId)) {
        if (reply.local != null) sendReplyFeedback(groupId, reply, tx("common.session_disabled"));
        return;
    }
    if ("toggle".equals(args.id)) {
        handleToggle(groupId, senderUin, text, reply);
        return;
    }
    boolean yes = "yes".equals(args.id);
    if (yes || "vote".equals(args.id)) {
        if (!isEnabled(groupId, "vote")) {
            if (!yes) sendReplyFeedback(groupId, reply, tx("vote.feature_off", new TextVars().put("cmd", cmd("toggle"))));
            return;
        }
        if (yes) {
            handleVoteYes(groupId, senderUin);
            return;
        }
        if ("set".equals(args.subCommand)) {
            handleVoteSet(groupId, senderUin, text, reply);
            return;
        }
    }
    CommandHandler handler = (CommandHandler) commandHandlers.get(args.id);
    if (handler != null) handler.handle(groupId, senderUin, args, reply);
}

// 有些消息只有 atList。BeanShell 直接访问不存在的字段会中止整条指令。
public Map readMessageAtMap(Object msg) {
    Class type = msg.getClass();
    try {
        Object labels;
        try {
            labels = type.getField("atMap").get(msg);
        } catch (NoSuchFieldException missingField) {
            labels = type.getMethod("getAtMap", new Class[0]).invoke(msg, new Object[0]);
        }
        if (labels instanceof Map) return (Map) labels;
    } catch (ReflectiveOperationException unavailable) { }
    return null;
}

// ==================== 自发消息回显 / 消息缓存 / 撤回 ====================
public Object readFieldValue(Object obj, String name) {
    if (obj == null || name == null) return null;
    Class c = obj.getClass();
    while (c != null && c != Object.class) {
        try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(obj);
        } catch (NoSuchFieldException missing) {
            // 继续向父类查找
        } catch (Throwable t) {
            return null;
        }
        c = c.getSuperclass();
    }
    try {
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        Method m = obj.getClass().getMethod("get" + cap, new Class[0]);
        m.setAccessible(true);
        return m.invoke(obj, new Object[0]);
    } catch (Throwable t) { }
    return null;
}

String firstStringField(Object obj, String a, String b, String c) {
    String[] names = new String[3];
    names[0] = a; names[1] = b; names[2] = c;
    for (int i = 0; i < names.length; i++) {
        if (names[i] == null) continue;
        Object v = readFieldValue(obj, names[i]);
        if (v == null) continue;
        String s = String.valueOf(v);
        if (!s.isEmpty() && !"null".equals(s) && !"0".equals(s)) return s;
    }
    return null;
}

long firstLongField(Object obj, String a, String b, String c) {
    String[] names = new String[3];
    names[0] = a; names[1] = b; names[2] = c;
    for (int i = 0; i < names.length; i++) {
        if (names[i] == null) continue;
        Object v = readFieldValue(obj, names[i]);
        if (v == null) continue;
        if (v instanceof Number) return ((Number) v).longValue();
        try { return Long.parseLong(String.valueOf(v).trim()); } catch (Exception e) { }
    }
    return 0L;
}

public void captureQuote(Object msg, CommandReply reply) {
    if (msg == null || reply == null) return;
    try {
        Object data = readFieldValue(msg, "data");
        if (data == null) return;
        Object els = readFieldValue(data, "elements");
        if (!(els instanceof List)) return;
        List elements = (List) els;
        for (int i = 0; i < elements.size(); i++) {
            Object el = elements.get(i);
            Object re = readFieldValue(el, "replyElement");
            if (re == null) continue;
            long mid = firstLongField(re, "replayMsgId", "replyMsgId", "msgId");
            if (mid <= 0L) continue;
            String sender = firstStringField(re, "senderUin", "uin", null);
            if (sender == null) {
                String uid = firstStringField(re, "senderUidStr", "senderUid", null);
                if (uid != null) {
                    try { sender = getUinFromUid(uid); } catch (Exception e2) { }
                }
            }
            reply.hasQuote = true;
            reply.quoteMsgId = mid;
            reply.quoteSenderUin = sender;
            reply.quoteText = firstStringField(re, "sourceMsgText", null, null);
            return;
        }
    } catch (Exception e) { log("引用解析失败: " + e); }
}

String normalizeOutText(String s) {
    if (s == null) return "";
    return s.replaceAll("\\s+", " ").trim();
}

public void addOutbox(GroupState state, String text, boolean voteStatus, long rev) {
    if (state == null) return;
    TrackedOut item = new TrackedOut();
    item.text = normalizeOutText(text);
    item.ts = System.currentTimeMillis();
    item.voteStatus = voteStatus;
    item.rev = rev;
    synchronized (state) {
        long now = System.currentTimeMillis();
        Iterator it = state.outbox.iterator();
        while (it.hasNext()) {
            TrackedOut old = (TrackedOut) it.next();
            if (now - old.ts > 30000L) it.remove();
        }
        while (state.outbox.size() >= 50) state.outbox.removeFirst();
        state.outbox.addLast(item);
    }
}

public boolean handleSelfEcho(String groupId, Object msg) {
    String incoming = normalizeOutText(msg.msg);
    if (incoming.isEmpty()) return false;
    GroupState state = getGroupState(groupId);
    long now = System.currentTimeMillis();
    TrackedOut hit = null;
    boolean matched = false;
    synchronized (state) {
        Iterator it = state.outbox.iterator();
        while (it.hasNext()) {
            TrackedOut o = (TrackedOut) it.next();
            if (now - o.ts > 30000L) { it.remove(); continue; }
            if (o.text.equals(incoming)) { hit = o; matched = true; break; }
        }
        if (hit == null) {
            Iterator it2 = state.outbox.iterator();
            while (it2.hasNext()) {
                TrackedOut o = (TrackedOut) it2.next();
                if (now - o.ts > 15000L) continue;
                if (!o.text.isEmpty() && incoming.indexOf(o.text) >= 0) { hit = o; matched = true; break; }
            }
        }
        if (hit == null) {
            TrackedOut only = null;
            int recent = 0;
            Iterator it3 = state.outbox.iterator();
            while (it3.hasNext()) {
                TrackedOut o = (TrackedOut) it3.next();
                if (now - o.ts <= 8000L) { recent++; only = o; }
            }
            if (recent == 1 && only != null && !only.text.isEmpty()) {
                String a = only.text.length() > 20 ? only.text.substring(0, 20) : only.text;
                String b = incoming.length() > 20 ? incoming.substring(0, 20) : incoming;
                if (a.equals(b)) { hit = only; matched = true; }
            }
        }
        if (hit != null) {
            state.outbox.remove(hit);
            if (hit.voteStatus && hit.rev == state.voteStatusRev) {
                state.voteStatusMsgId = msg.msgId;
            }
        }
    }
    return matched;
}

public void rememberMessage(String groupId, Object msg) {
    if (pluginStopped || msg == null || msg.msg == null) return;
    long mid = msg.msgId;
    if (mid == 0L) return;
    long ts = msg.time;
    if (ts > 0L && ts < 100000000000L) ts = ts * 1000L;
    if (ts <= 0L) ts = System.currentTimeMillis();
    GroupState state = getGroupState(groupId);
    synchronized (state) {
        Long key = Long.valueOf(mid);
        if (state.msgCacheIds.contains(key)) return;
        CachedMsg c = new CachedMsg();
        c.msgId = mid;
        c.senderUin = String.valueOf((Object) msg.userUin);
        c.ts = ts;
        c.text = msg.msg;
        state.msgCache.addLast(c);
        state.msgCacheIds.add(key);
        int cap = getRecallCacheSize();
        while (state.msgCache.size() > cap) {
            CachedMsg old = (CachedMsg) state.msgCache.removeFirst();
            state.msgCacheIds.remove(Long.valueOf(old.msgId));
        }
    }
}

public void removeCached(String groupId, long msgId) {
    GroupState state = getGroupState(groupId);
    synchronized (state) {
        state.msgCacheIds.remove(Long.valueOf(msgId));
        Iterator it = state.msgCache.iterator();
        while (it.hasNext()) {
            CachedMsg c = (CachedMsg) it.next();
            if (c.msgId == msgId) { it.remove(); break; }
        }
    }
}

public void recallQuoted(String groupId, CommandReply reply) {
    if (reply == null || reply.quoteMsgId == 0L) {
        sendReplyFeedback(groupId, reply, tx("recall.usage", new TextVars().put("cmd", cmd("recall"))));
        return;
    }
    try {
        recallMsg(2, groupId, reply.quoteMsgId);
        log("撤回引用消息 群=" + groupId + " msg=" + reply.quoteMsgId);
        sendReplyFeedback(groupId, reply, tx("recall.quote_done"));
    } catch (Exception e) {
        String err = e.getMessage() == null ? e.toString() : String.valueOf(e.getMessage());
        sendReplyFeedback(groupId, reply, tx("recall.quote_failed", new TextVars().put("error", err)));
    }
}

public void startBulkRecall(String groupId, String target, int count, CommandReply reply) {
    GroupState state = getGroupState(groupId);
    ArrayList ids = new ArrayList();
    long maxAge = getRecallMaxAgeMs();
    synchronized (state) {
        long cutoff = System.currentTimeMillis() - maxAge;
        Iterator it = state.msgCache.descendingIterator();
        while (it.hasNext() && ids.size() < count) {
            CachedMsg c = (CachedMsg) it.next();
            if (c.senderUin == null || !c.senderUin.equals(target)) continue;
            if (maxAge > 0L && c.ts > 0L && c.ts < cutoff) continue;
            ids.add(Long.valueOf(c.msgId));
        }
    }
    String name = getMemberDisplayName(groupId, target);
    if (ids.isEmpty()) {
        sendReplyFeedback(groupId, reply, tx("recall.cache_empty", new TextVars().put("targetName", name).put("target", target)));
        return;
    }
    final String gid = groupId;
    final String tgt = target;
    final String tgtName = name;
    final ArrayList recallIds = ids;
    final CommandReply cmdReply = reply;
    TimerTask job = new TimerTask() {
        public void run() {
            int ok = 0;
            int fail = 0;
            try {
                for (int i = 0; i < recallIds.size(); i++) {
                    if (pluginStopped) break;
                    long mid = ((Long) recallIds.get(i)).longValue();
                    try {
                        recallMsg(2, gid, mid);
                        removeCached(gid, mid);
                        ok++;
                        log("撤回消息 群=" + gid + " msg=" + mid);
                    } catch (Exception e) {
                        fail++;
                        log("撤回消息失败 群=" + gid + " msg=" + mid + " " + e);
                    }
                    try { Thread.sleep(200L); } catch (InterruptedException ie) { break; }
                }
            } catch (Exception e) {
                log("批量撤回异常 群=" + gid + " " + e);
            }
            String text = tx("recall.done", new TextVars().put("ok", ok).put("fail", fail).put("targetName", tgtName).put("target", tgt));
            if (cmdReply != null && cmdReply.local == null) sendReplyFeedback(gid, cmdReply, text);
            else sendFeedback(gid, text);
        }
    };
    if (!scheduleModerationTask(state, job, 0L, 0L)) {
        sendReplyFeedback(groupId, reply, tx("recall.failed", new TextVars().put("error", tx("recall.schedule_failed"))));
    }
}

// ==================== 投票状态单消息模式 ====================
public boolean voteRecallEnabled(String groupId) {
    return isEnabled(groupId, "voterecall");
}

public void queueVoteStatus(String groupId, String text, boolean isFinal) {
    if (pluginStopped || text == null) return;
    GroupState state = getGroupState(groupId);
    synchronized (state) {
        state.voteStatusPendingText = text;
        state.voteStatusPendingFinal = isFinal;
        state.voteStatusDirty = true;
        if (!state.voteStatusFlushScheduled) {
            scheduleVoteStatusFlush(groupId, state, isFinal ? 250L : 600L);
        }
    }
}

public void scheduleVoteStatusFlush(String groupId, GroupState state, long delayMs) {
    if (pluginStopped || state.voteStatusFlushScheduled) return;
    TimerTask job = new TimerTask() { public void run() { flushVoteStatus(groupId, state, this); } };
    if (scheduleModerationTask(state, job, delayMs, 0L)) {
        state.voteStatusFlushScheduled = true;
        state.voteStatusFlushTask = job;
    } else {
        state.voteStatusFlushScheduled = false;
    }
}

public void flushVoteStatus(String groupId, GroupState state, TimerTask task) {
    if (pluginStopped) return;
    long oldId;
    String text;
    long rev;
    synchronized (state) {
        if (state.voteStatusFlushTask != task) return;
        state.voteStatusFlushTask = null;
        state.voteStatusFlushScheduled = false;
        if (!state.voteStatusDirty || state.voteStatusPendingText == null) return;
        state.voteStatusDirty = false;
        text = state.voteStatusPendingText;
        state.voteStatusPendingText = null;
        state.voteStatusPendingFinal = false;
        oldId = state.voteStatusMsgId;
        state.voteStatusMsgId = 0L;
        rev = ++state.voteStatusRev;
    }
    if (!isSessionEnabled(groupId) || !voteRecallEnabled(groupId)) {
        synchronized (state) {
            state.voteStatusDirty = false;
            state.voteStatusPendingText = null;
        }
        return;
    }
    if (oldId != 0L) {
        try { recallMsg(2, groupId, oldId); }
        catch (Exception e) { log("撤回旧投票状态失败 群=" + groupId + " msg=" + oldId + " " + e); }
    }
    try {
        addOutbox(state, text, true, rev);
        sendMsg(groupId, text, 2);
    } catch (Exception e) {
        log("发送投票状态失败 群=" + groupId + " " + e);
    }
    boolean again;
    synchronized (state) {
        again = state.voteStatusDirty && state.voteStatusPendingText != null;
        if (again && !state.voteStatusFlushScheduled) scheduleVoteStatusFlush(groupId, state, 250L);
    }
}

public void discardVoteStatus(String groupId, GroupState state, boolean doRecall) {
    long oldId;
    synchronized (state) {
        if (state.voteStatusFlushTask != null) cancelModerationTask(state.voteStatusFlushTask);
        state.voteStatusFlushTask = null;
        state.voteStatusFlushScheduled = false;
        state.voteStatusDirty = false;
        state.voteStatusPendingText = null;
        state.voteStatusPendingFinal = false;
        oldId = state.voteStatusMsgId;
        state.voteStatusMsgId = 0L;
        Iterator it = state.outbox.iterator();
        while (it.hasNext()) {
            TrackedOut o = (TrackedOut) it.next();
            if (o.voteStatus) it.remove();
        }
    }
    if (doRecall && oldId != 0L) {
        try { recallMsg(2, groupId, oldId); }
        catch (Exception e) { log("撤回投票状态失败 群=" + groupId + " msg=" + oldId + " " + e); }
    }
}

public void handleGroupMessage(String groupId, String senderUin, Object msg) {
    String trimmed = msg.msg.trim();
    if (isSessionEnabled(groupId)) rememberMessage(groupId, msg);
    if (trimmed.startsWith("/")) {
        CommandReply reply = new CommandReply();
        reply.messageId = msg.msgId;
        captureQuote(msg, reply);
        List atList = null;
        Map atMap = null;
        if (trimmed.indexOf("@") >= 0) {
            atList = msg.atList;
            atMap = readMessageAtMap(msg);
        }
        dispatchGroupCommand(groupId, senderUin, normalizeArguments(trimmed), atList, atMap, reply);
        return;
    }

    if (!isSessionEnabled(groupId)) return;
    if (isEnabled(groupId, "muteonat") && atMe(msg) && !isProtected(groupId, senderUin, myUin)) {
        String defaultTime = getGlobalConfig("default_mute_time", "2592000");
        try {
            shutUp(groupId, senderUin, Integer.parseInt(defaultTime));
        } catch (Exception e) { log("muteOnAtError: " + e); }
        return;
    }

    if (trimmed.startsWith("我要头衔") && isEnabled(groupId, "selftitle")) {
        try {
            String title = trimmed.substring(4).trim();
            if (!title.isEmpty()) setGroupMemberTitle(groupId, senderUin, title);
        } catch (Exception e) { }
    }
}

public boolean atMe(Object msg) {
    if (msg == null || msg.atList == null || msg.atList.size() == 0) return false;
    for (Object uin : new ArrayList(msg.atList)) {
        if (uin != null && uin.toString().equals(myUin)) return true;
    }
    return false;
}

public void handleVoteSet(String groupId, String operatorUin, String text, CommandReply reply) {
    if (!isOwnerOrDelegate(groupId, operatorUin)) {
        sendReplyFeedback(groupId, reply, tx("vote.set_perm")); return;
    }

    String vcmd = cmd("vote");
    String[] parts = text.split("\\s+");
    if (parts.length < 4) {
        sendReplyFeedback(groupId, reply, tx("vote.set_usage", new TextVars().put("cmd", vcmd)));
        return;
    }

    String key = parts[2].toLowerCase();
    String value = parts[3];

    if ("count".equals(key)) {
        try {
            int count = Integer.parseInt(value);
            if (count < 2 || count > 50) {
                sendReplyFeedback(groupId, reply, tx("vote.count_range")); return;
            }
            setGlobalConfig("vote_count", String.valueOf(count));
            sendReplyFeedback(groupId, reply, tx("vote.count_done", new TextVars()
                .put("count", count).put("operator", operatorUin)));
        } catch (Exception e) {
            sendReplyFeedback(groupId, reply, tx("vote.count_usage", new TextVars().put("cmd", vcmd)));
        }
    } else if ("timeout".equals(key)) {
        try {
            int timeout = Integer.parseInt(value);
            if (timeout < 10 || timeout > 3600) {
                sendReplyFeedback(groupId, reply, tx("vote.timeout_range")); return;
            }
            setGlobalConfig("vote_timeout", String.valueOf(timeout));
            sendReplyFeedback(groupId, reply, tx("vote.timeout_done", new TextVars()
                .put("seconds", timeout).put("operator", operatorUin)));
        } catch (Exception e) {
            sendReplyFeedback(groupId, reply, tx("vote.timeout_usage", new TextVars().put("cmd", vcmd)));
        }
    } else {
        sendReplyFeedback(groupId, reply, tx("vote.set_unknown", new TextVars().put("key", key)));
    }
}

String[] groupFeatureKeys = {"muteonat", "autoban", "selftitle", "unmutedelegate", "unbandelegate", "vote", "voterecall"};

// 只在锁内提交配置与任务状态。QQ 的回复可能等待另一条同群回调。
public String changeSessionEnabled(String groupId, boolean enabled, String operatorUin) {
    GroupState group = getGroupState(groupId);
    synchronized (group) {
        if (pluginStopped) return tx("session.plugin_stopped");
        if (isSessionEnabled(groupId) == enabled) {
            return enabled ? tx("session.already_on") : tx("session.already_off");
        }
        if (enabled) appendLine(getEnabledFile(), groupId);
        else removeLine(getEnabledFile(), groupId);
        if (isSessionEnabled(groupId) != enabled) return tx("session.save_failed");
        if (enabled) {
            if (isEnabled(groupId, "unmutedelegate")) {
                watchDelegateMutes(groupId, group);
                refreshMutedMembers(groupId, group, true);
            }
            if (isEnabled(groupId, "unbandelegate")) {
                startDelegateBanScan(groupId, group);
                sweepDelegateBanList(groupId);
            }
        } else {
            clearVote(group);
            cancelGroupUnmutes(group);
            discardVoteStatus(groupId, group, false);
            group.muteRevision++;
            group.pendingDepartures.clear();
            group.mutedUntil.clear();
            group.muteListLoaded = false;
        }
        return tx(enabled ? "session.enabled" : "session.disabled", new TextVars().put("operator", operatorUin));
    }
}

// ==================== /toggle 特殊处理（因为 atList 可能吃掉 feature 名） ====================
public void handleToggle(String groupId, String operatorUin, String text, CommandReply reply) {
    if (!isOwnerOrDelegate(groupId, operatorUin)) {
        sendReplyFeedback(groupId, reply, tx("toggle.perm_denied")); return;
    }

    String features = featureListText();
    String[] parts = text.split("\\s+");
    if (parts.length < 3) {
        sendReplyFeedback(groupId, reply, tx("toggle.usage", new TextVars()
            .put("cmd", cmd("toggle")).put("features", features)));
        return;
    }
    String feature = parts[1].toLowerCase(Locale.ROOT);
    String state = parts[2].toLowerCase(Locale.ROOT);
    if (!"on".equals(state) && !"off".equals(state)) {
        sendReplyFeedback(groupId, reply, tx("toggle.bad_state", new TextVars()
            .put("cmd", cmd("toggle")).put("feature", feature)));
        return;
    }

    int featureIndex = Arrays.asList(groupFeatureKeys).indexOf(feature);
    if (featureIndex < 0) {
        sendReplyFeedback(groupId, reply, tx("toggle.unknown", new TextVars()
            .put("feature", feature).put("features", features)));
        return;
    }
    boolean enabled = "on".equals(state);
    GroupState group = getGroupState(groupId);
    String extra = "";
    boolean saved = false;
    synchronized (group) {
        if (pluginStopped || !isSessionEnabled(groupId)) return;
        if (setGroupConfig(groupId, feature, enabled ? "on" : null)) {
            saved = true;
            if ("autoban".equals(feature)) {
                if (enabled) refreshMutedMembers(groupId, group, false);
                else {
                    group.muteRevision++;
                    group.pendingDepartures.clear();
                    group.mutedUntil.clear();
                    group.muteListLoaded = false;
                }
            } else if ("unmutedelegate".equals(feature)) {
                if (enabled) {
                    watchDelegateMutes(groupId, group);
                    refreshMutedMembers(groupId, group, true);
                } else {
                    group.muteRevision++;
                    cancelGroupUnmutes(group);
                }
            } else if ("unbandelegate".equals(feature)) {
                if (enabled) {
                    sweepDelegateBanList(groupId);
                    startDelegateBanScan(groupId, group);
                } else {
                    group.muteRevision++;
                    cancelDelegateBanScan(group);
                }
            } else if ("vote".equals(feature) && !enabled) {
                if (group.vote != null) extra = tx("toggle.vote_cancelled_extra");
                clearVote(group);
                discardVoteStatus(groupId, group, false);
            } else if ("voterecall".equals(feature) && !enabled) {
                discardVoteStatus(groupId, group, false);
            }
        }
    }
    if (!saved) {
        sendReplyFeedback(groupId, reply, tx("toggle.save_failed"));
        return;
    }
    TextVars tv = new TextVars()
        .put("name", featureName(feature))
        .put("extra", extra)
        .put("operator", operatorUin);
    sendReplyFeedback(groupId, reply, tx(enabled ? "toggle.result_on" : "toggle.result_off", tv));
}

// ==================== QFun 本机菜单 ====================
boolean isToggleAction(String action) {
    if (action == null) return false;
    return action.startsWith(cmd("toggle") + " ");
}
class MenuPage {
    String title;
    String message;
    String status;
    Map choices = new LinkedHashMap();  // 操作 -> 显示文字，按菜单顺序排列
    Set enabledFeatures;                // 仅开关页使用，空集合表示全部关闭
    String positiveLabel;
    String positiveAction;
    String negativeLabel = "关闭";
    String back;
    String neutralLabel;
    String neutralAction;
    String notice;
}

class GroupMenu {
    String groupId;
    String groupLabel;
    String target;
    Object activity;
    Object dialog;
    MenuPage page;
    boolean loading;
    boolean binding;
    int pendingSwitches;
    boolean closeWhenSaved;
}

ExecutorService menuWorker = Executors.newFixedThreadPool(1);
Object menuLock = new Object();
volatile GroupMenu activeMenu = null;

public void closeGroupMenu(GroupMenu menu) {
    if (menu == null) return;
    synchronized (menuLock) {
        if (activeMenu == menu) activeMenu = null;
    }
    menu.activity.runOnUiThread(new Runnable() {
        public void run() {
            if (menu.dialog != null) menu.dialog.dismiss();
        }
    });
}

public boolean hasMenuWindow(GroupMenu menu) {
    return getNowActivity() == menu.activity && !menu.activity.isFinishing() && !menu.activity.isDestroyed();
}

public void openGroupMenu(int type, String peerUin, String name) {
    startGroupMenu(type, peerUin, name, null);
}

public void openMemberMenu(Object msg) {
    if (pluginStopped) return;
    if (msg == null || msg.type != 2) { toast("请在群聊中使用成员管理"); return; }
    String target = msg.userUin;
    if (target == null || !target.matches("[1-9][0-9]{3,11}")) {
        toast("无法识别这条消息的发送者"); return;
    }
    startGroupMenu(msg.type, msg.peerUin, null, target);
}

public void startGroupMenu(int type, String groupId, String name, String target) {
    if (pluginStopped) return;
    if (type != 2 || groupId == null || !groupId.matches("[1-9][0-9]*")) {
        toast("请在群聊中打开群管菜单"); return;
    }
    Object activity = getNowActivity();
    if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
        toast("请回到群聊后重新打开菜单"); return;
    }
    GroupMenu menu = new GroupMenu();
    menu.activity = activity;
    menu.groupId = groupId;
    menu.groupLabel = name == null || name.trim().isEmpty() || name.equals(groupId)
        ? "群 " + groupId : name + " · " + groupId;
    menu.target = target;
    GroupMenu previous;
    synchronized (menuLock) {
        if (pluginStopped) return;
        previous = activeMenu;
        activeMenu = menu;
    }
    closeGroupMenu(previous);
    loadMenuPage(menu, target == null ? "home" : "member");
}

// 文件和 QQ 接口在后台访问，显示和关闭弹窗在前台 Activity 的主线程进行。
public void loadMenuPage(GroupMenu menu, String action) {
    if (pluginStopped || activeMenu != menu) return;
    try {
        menuWorker.execute(new Runnable() {
            public void run() {
                try {
                    if (pluginStopped || activeMenu != menu) return;
                    if (!hasMenuWindow(menu)) { closeGroupMenu(menu); return; }
                    MenuPage page = buildMenuPage(menu, action);
                    menu.activity.runOnUiThread(new Runnable() {
                        public void run() { showMenuPage(menu, page, isToggleAction(action)); }
                    });
                } catch (Exception e) {
                    log("读取群管菜单失败 群=" + menu.groupId + " " + e);
                    if (activeMenu == menu) { closeGroupMenu(menu); toast("无法读取群管菜单"); }
                }
            }
        });
    } catch (RejectedExecutionException ignored) { } // 插件已卸载
}

public MenuPage buildMenuPage(GroupMenu menu, String action) {
    String groupId = menu.groupId;
    String target = menu.target;
    String notice = null;
    MenuPage page = new MenuPage();
    if (action.startsWith("/")) {
        CommandReply reply = new CommandReply();
        reply.local = new StringBuilder();
        dispatchGroupCommand(groupId, myUin, action, null, null, reply);
        String result = reply.local.toString().replaceAll("\\[atUin=([0-9]+)\\]", "$1");
        if (isToggleAction(action) || cmd("on").equals(action) || cmd("off").equals(action)) {
            notice = result;
            action = target == null ? "home" : "member";
        } else {
            page.title = target == null ? "查询结果" : "成员管理结果";
            page.message = result;
            page.negativeLabel = "返回";
            page.back = target == null ? "lists" : "member";
            return page;
        }
    }
    page.notice = notice;
    if (!isSessionEnabled(groupId)) {
        page.title = "群管菜单";
        page.status = "已停用";
        page.message = "启用后，可调整本群功能，也可长按群消息管理成员。";
        page.positiveLabel = "启用群管";
        page.positiveAction = cmd("on");
    } else if ("home".equals(action)) {
        page.title = "群管菜单";
        page.status = "已启用";
        page.enabledFeatures = new HashSet();
        for (int i = 0; i < groupFeatureKeys.length; i++) {
            String key = groupFeatureKeys[i];
            page.choices.put(key, featureName(key));
            if (isEnabled(groupId, key)) page.enabledFeatures.add(key);
        }
        page.neutralLabel = "名单与投票";
        page.neutralAction = "lists";
        page.negativeLabel = "停用群管";
        page.back = "disable";
        page.positiveLabel = "完成";
    } else if ("lists".equals(action)) {
        page.title = "名单与投票";
        page.choices.put(cmd("mute") + " list", "禁言名单");
        page.choices.put(cmd("ban") + " list", "本群黑名单");
        page.choices.put(cmd("admin") + " list", "全局代管名单");
        page.choices.put(cmd("vote") + " status", "当前投票");
        page.negativeLabel = "返回";
        page.back = "home";
    } else if ("disable".equals(action)) {
        page.title = "停用本群群管";
        page.message = "停用后会取消本群正在进行的投票。";
        page.positiveLabel = "停用";
        page.positiveAction = cmd("off");
        page.negativeLabel = "返回";
        page.back = "home";
    } else if ("member".equals(action)) {
        String name = getMemberDisplayName(groupId, target);
        page.title = "管理 " + (target.equals(name) ? target : name + "（" + target + "）");
        page.choices.put("duration", "禁言…");
        page.choices.put(cmd("unmute") + " " + target, "解除禁言");
        page.choices.put("kick", "踢出本群…");
        page.choices.put("ban", "踢出并拉黑…");
    } else if ("duration".equals(action)) {
        page.title = "禁言时长 · " + target;
        String mute = cmd("mute") + " " + target + " ";
        page.choices.put(mute + "10m", "10 分钟");
        page.choices.put(mute + "1h", "1 小时");
        page.choices.put(mute + "1d", "1 天");
        page.choices.put(mute + "7d", "7 天");
        page.negativeLabel = "返回";
        page.back = "member";
    } else if ("kick".equals(action) || "ban".equals(action)) {
        boolean ban = "ban".equals(action);
        page.title = ban ? "踢出并拉黑" : "踢出本群";
        page.message = "成员 QQ  " + target
            + (ban ? "\n拉黑后，QQ 将拒绝该成员再次申请入群。" : "");
        page.positiveLabel = ban ? "踢出并拉黑" : "踢出";
        page.positiveAction = cmd(action) + " " + target;
        page.negativeLabel = "返回";
        page.back = "member";
    }
    return page;
}

// 开关按点按顺序保存。导航和确认按钮只接受当前页的一次操作。
public boolean selectMenuAction(GroupMenu menu, MenuPage page, String action) {
    if (pluginStopped || menu != activeMenu || menu.page != page || menu.loading || !menu.dialog.isShowing()) return false;
    if (isToggleAction(action)) {
        menu.pendingSwitches++;
        menu.dialog.setCancelable(false);
        loadMenuPage(menu, action);
    } else if (action == null) {
        if (menu.pendingSwitches == 0) closeGroupMenu(menu);
        else {
            menu.loading = true;
            menu.closeWhenSaved = true;
            Object done = menu.dialog.getWindow().getDecorView().findViewWithTag(page.positiveLabel);
            done.setText("保存中…");
            done.setEnabled(false);
        }
    } else {
        menu.loading = true;
        loadMenuPage(menu, action);
    }
    return true;
}

class MenuColors {
    int panel, surface, text, muted, line, accent, onAccent, track, activeTint, activeText, danger, onDanger, ripple;
}

public MenuColors menuColors(boolean night) {
    MenuColors c = new MenuColors();
    c.panel = Color.parseColor(night ? "#171F28" : "#FFFFFF");
    c.surface = Color.parseColor(night ? "#23303D" : "#F5F6FA");
    c.text = Color.parseColor(night ? "#EFF5FA" : "#142530");
    c.muted = Color.parseColor(night ? "#B0C1CD" : "#506674");
    c.line = Color.parseColor(night ? "#384857" : "#DEE6EC");
    c.accent = Color.parseColor(night ? "#40D6F5" : "#00CAFC");
    c.onAccent = Color.parseColor("#053344");
    c.track = Color.parseColor(night ? "#657A89" : "#718592");
    c.activeTint = Color.parseColor(night ? "#123D48" : "#DCF7FC");
    c.activeText = Color.parseColor(night ? "#85E3F6" : "#005D75");
    c.danger = Color.parseColor(night ? "#FFB4AB" : "#A83435");
    c.onDanger = Color.parseColor(night ? "#590F14" : "#FFFFFF");
    c.ripple = Color.parseColor(night ? "#26FFFFFF" : "#18093E51");
    return c;
}

public int menuDp(Object ctx, int dp) {
    return Math.round(ctx.getResources().getDisplayMetrics().density * dp);
}

public Object menuShape(Object ctx, int color, int radius) {
    Object shape = new GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius((float) menuDp(ctx, radius));
    return shape;
}

public Object menuRipple(Object ctx, int fill, int radius, MenuColors c) {
    if (fill == Color.TRANSPARENT)
        return new RippleDrawable(ColorStateList.valueOf(c.ripple), null, menuShape(ctx, Color.WHITE, radius));
    return new RippleDrawable(ColorStateList.valueOf(c.ripple), menuShape(ctx, fill, radius), null);
}

public void menuPad(Object v, int x, int y) {
    int dx = menuDp(v.getContext(), x);
    int dy = menuDp(v.getContext(), y);
    v.setPadding(dx, dy, dx, dy);
}

public Object menuText(Object ctx, String value, int sp, int color, boolean medium) {
    Object v = new TextView(ctx);
    v.setText(value);
    v.setTextColor(color);
    v.setTextSize((float) sp);
    if (medium) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    v.setIncludeFontPadding(false);
    return v;
}

public Object menuColumn(Object ctx) {
    Object box = new LinearLayout(ctx);
    box.setOrientation(LinearLayout.VERTICAL);
    return box;
}

public void menuAdd(Object parent, Object child, int gap) {
    Object params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = menuDp(parent.getContext(), gap);
    parent.addView(child, params);
}

public void menuBind(Object view, GroupMenu menu, MenuPage page, String action) {
    view.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { selectMenuAction(menu, page, action); }
    });
}

public Object menuNav(Object ctx, GroupMenu menu, MenuPage page, String label, String action, MenuColors c) {
    Object row = new LinearLayout(ctx);
    row.setTag(action);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(menuDp(ctx, 50));
    row.setFocusable(true);
    menuPad(row, 14, 10);
    row.setBackground(menuRipple(ctx, action.equals(page.neutralAction) ? c.surface : Color.TRANSPARENT, 12, c));
    Object name = menuText(ctx, label, 15, c.text, true);
    row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
    Object arrow = menuText(ctx, "›", 23, c.muted, false);
    row.addView(arrow);
    row.setContentDescription(label);
    name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    menuBind(row, menu, page, action);
    return row;
}

public Object menuKnob(Object ctx, int color) {
    Object base = menuShape(ctx, Color.TRANSPARENT, 16);
    base.setSize(menuDp(ctx, 22), menuDp(ctx, 22));
    Drawable[] layers = { base, menuShape(ctx, color, 16) };
    Object knob = new LayerDrawable(layers);
    int inset = menuDp(ctx, 3);
    knob.setLayerInset(1, inset, inset, inset, inset);
    return knob;
}

public Object menuTrack(Object ctx, int color) {
    Object track = menuShape(ctx, color, 20);
    track.setSize(menuDp(ctx, 42), menuDp(ctx, 22));
    return track;
}

public Object menuSwitch(Object ctx, GroupMenu menu, MenuPage page, String key, String label, String hint, MenuColors c) {
    Object sw = new Switch(ctx);
    sw.setTag(key);
    sw.setGravity(Gravity.CENTER_VERTICAL);
    sw.setMinimumHeight(menuDp(ctx, 58));
    sw.setTextSize(16f);
    sw.setTextColor(c.text);
    sw.setAllCaps(false);
    sw.setIncludeFontPadding(false);
    sw.setShowText(false);
    sw.setSplitTrack(false);
    sw.setSwitchMinWidth(menuDp(ctx, 42));
    sw.setSwitchPadding(menuDp(ctx, 10));
    menuPad(sw, 14, 10);
    sw.setBackground(menuRipple(ctx, Color.TRANSPARENT, 12, c));
    Object caption = new SpannableString(label + "\n" + hint);
    int end = caption.length();
    caption.setSpan(new RelativeSizeSpan(0.78f), label.length() + 1, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    caption.setSpan(new ForegroundColorSpan(c.muted), label.length() + 1, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    sw.setSingleLine(false);
    sw.setText(caption);

    int[] checkedState = { android.R.attr.state_checked };
    Object track = new StateListDrawable();
    track.addState(checkedState, menuTrack(ctx, c.accent));
    track.addState(new int[0], menuTrack(ctx, c.track));
    Object thumb = new StateListDrawable();
    thumb.addState(checkedState, menuKnob(ctx, c.onAccent));
    thumb.addState(new int[0], menuKnob(ctx, Color.WHITE));
    sw.setTrackDrawable(track);
    sw.setThumbDrawable(thumb);
    sw.setTrackTintList(null);
    sw.setThumbTintList(null);
    sw.setChecked(page.enabledFeatures.contains(key));
    // 拖动和点按都会经过 checked 监听。回显持久化结果时避免再次提交。
    sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
        public void onCheckedChanged(CompoundButton button, boolean checked) {
            if (menu.binding) return;
            if (!selectMenuAction(menu, page, cmd("toggle") + " " + key + (checked ? " on" : " off"))) {
                button.setChecked(page.enabledFeatures.contains(key));
            }
        }
    });
    return sw;
}

public Object menuButton(Object ctx, GroupMenu menu, MenuPage page, String label, String action, boolean primary, MenuColors c) {
    boolean destructive = cmd("off").equals(action) || (action != null && (action.startsWith(cmd("kick") + " ") || action.startsWith(cmd("ban") + " ")));
    Object button = new Button(ctx);
    button.setTag(action == null ? label : action);
    button.setAllCaps(false);
    button.setSingleLine(false);
    button.setText(label);
    button.setTextSize(15f);
    button.setTextColor(destructive ? c.onDanger : (primary ? c.onAccent : ("disable".equals(action) ? c.danger : c.text)));
    button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    button.setStateListAnimator(null);
    button.setBackgroundTintList(null);
    button.setBackground(menuRipple(ctx, destructive ? c.danger : (primary ? c.accent : c.surface), 14, c));
    button.setMinWidth(0);
    button.setMinimumWidth(0);
    button.setMinHeight(0);
    button.setMinimumHeight(menuDp(ctx, 48));
    menuPad(button, 8, 8);
    menuBind(button, menu, page, action);
    return button;
}

public Object buildMenuView(GroupMenu menu, MenuPage page, MenuColors c) {
    Object ctx = menu.dialog.getContext();
    Object scroll = new ScrollView(ctx);
    scroll.setTag("panel");
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setBackground(menuShape(ctx, c.panel, 24));
    scroll.setClipToOutline(true);
    Object body = menuColumn(ctx);
    menuPad(body, 20, 20);
    scroll.addView(body);
    Object header = new LinearLayout(ctx);
    header.setGravity(Gravity.CENTER_VERTICAL);
    menuAdd(body, header, 0);
    Object accent = new View(ctx);
    accent.setBackground(menuShape(ctx, c.accent, 2));
    Object mark = new LinearLayout.LayoutParams(menuDp(ctx, 4), menuDp(ctx, 23));
    mark.rightMargin = menuDp(ctx, 9);
    header.addView(accent, mark);
    Object title = menuText(ctx, page.title, 22, c.text, true);
    title.setTag("title");
    header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
    if (page.status != null) {
        boolean enabled = page.enabledFeatures != null;
        Object status = menuText(ctx, page.status, 12, enabled ? c.activeText : c.muted, true);
        status.setTag("status");
        status.setBackground(menuShape(ctx, enabled ? c.activeTint : c.surface, 20));
        menuPad(status, 10, 5);
        Object badge = new LinearLayout.LayoutParams(-2, -2);
        badge.leftMargin = menuDp(ctx, 8);
        header.addView(status, badge);
    }
    Object group = menuText(ctx, menu.groupLabel, 14, c.muted, false);
    group.setTag("group");
    menuAdd(body, group, 7);
    if (page.message != null) {
        Object note = menuText(ctx, page.message, 15, c.text, false);
        note.setTag("message");
        note.setTextIsSelectable(true);
        note.setLineSpacing((float) menuDp(ctx, 3), 1f);
        menuPad(note, 14, 14);
        note.setBackground(menuShape(ctx, c.surface, 14));
        menuAdd(body, note, 18);
    }
    if (!page.choices.isEmpty()) {
        if (page.enabledFeatures != null) menuAdd(body, menuText(ctx, "本群功能", 13, c.muted, true), 17);
        Object card = menuColumn(ctx);
        card.setBackground(menuShape(ctx, c.surface, 15));
        card.setClipToOutline(true);
        menuAdd(body, card, page.enabledFeatures == null ? 18 : 8);
        int index = 0;
        for (Object option : page.choices.keySet()) {
            String key = (String) option;
            String label = (String) page.choices.get(key);
            if (index > 0) {
                Object line = new View(ctx);
                line.setBackgroundColor(c.line);
                Object inset = new LinearLayout.LayoutParams(-1, menuDp(ctx, 1));
                inset.leftMargin = inset.rightMargin = menuDp(ctx, 14);
                card.addView(line, inset);
            }
            Object row = page.enabledFeatures == null ? menuNav(ctx, menu, page, label, key, c)
                : menuSwitch(ctx, menu, page, key, label, featureHint(key), c);
            menuAdd(card, row, 0);
            index++;
        }
    }
    if (page.neutralLabel != null) {
        menuAdd(body, menuNav(ctx, menu, page, page.neutralLabel, page.neutralAction, c), 10);
    }
    Object footer = new LinearLayout(ctx);
    footer.setGravity(Gravity.CENTER_VERTICAL);
    menuAdd(body, footer, 16);
    boolean single = page.positiveLabel == null;
    Object secondary = menuButton(ctx, menu, page, page.negativeLabel, page.back, single, c);
    footer.addView(secondary, new LinearLayout.LayoutParams(0, -2, 1f));
    if (!single) {
        Object primary = menuButton(ctx, menu, page, page.positiveLabel, page.positiveAction, true, c);
        Object slot = new LinearLayout.LayoutParams(0, -2, 1f);
        slot.leftMargin = menuDp(ctx, 10);
        footer.addView(primary, slot);
    }
    return scroll;
}

public void showMenuPage(GroupMenu menu, MenuPage page, boolean switchResult) {
    if (pluginStopped || activeMenu != menu) return;
    try {
        if (!hasMenuWindow(menu)) { closeGroupMenu(menu); return; }
        if (menu.dialog != null && !menu.dialog.isShowing()) return;
        if (page.notice != null && !page.notice.isEmpty()) toast(page.notice);
        if (switchResult) {
            menu.pendingSwitches--;
            if (menu.pendingSwitches > 0) return;
            menu.dialog.setCancelable(true);
            if (menu.closeWhenSaved) { closeGroupMenu(menu); return; }
        }
        if (menu.page != null && menu.page.enabledFeatures != null && page.enabledFeatures != null) {
            menu.page.enabledFeatures = page.enabledFeatures;
            Object root = menu.dialog.getWindow().getDecorView();
            menu.binding = true;
            try {
                for (String key : groupFeatureKeys) {
                    root.findViewWithTag(key).setChecked(page.enabledFeatures.contains(key));
                }
            } finally { menu.binding = false; }
        } else {
            boolean night = (menu.activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            if (menu.dialog == null) {
                Object dialog = new Dialog(menu.activity, night ? android.R.style.Theme_Material_Dialog_NoActionBar
                    : android.R.style.Theme_Material_Light_Dialog_NoActionBar);
                dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                menu.dialog = dialog;
                dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    public void onDismiss(DialogInterface dismissed) {
                        synchronized (menuLock) { if (activeMenu == menu) activeMenu = null; }
                    }
                });
                dialog.setCanceledOnTouchOutside(true);
                Object window = dialog.getWindow();
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setGravity(Gravity.CENTER);
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setDimAmount(0.46f);
            }
            menu.page = page;
            Object scroll = buildMenuView(menu, page, menuColors(night));
            menu.dialog.setContentView(scroll);
            Object frame = new Rect();
            menu.activity.getWindow().getDecorView().getWindowVisibleDisplayFrame(frame);
            Object metrics = menu.activity.getResources().getDisplayMetrics();
            int width = frame.width() > 0 ? frame.width() : metrics.widthPixels;
            int height = frame.height() > 0 ? frame.height() : metrics.heightPixels;
            int margin = menuDp(menu.activity, 32);
            width = Math.min(menuDp(menu.activity, 420), Math.max(1, width - margin));
            height = Math.max(1, height - margin);
            scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
            menu.dialog.getWindow().setLayout(width, scroll.getMeasuredHeight());
            if (!menu.dialog.isShowing()) menu.dialog.show();
        }
        if (!switchResult) menu.loading = false;
    } catch (Exception e) {
        log("显示群管菜单失败 群=" + menu.groupId + " " + e);
        closeGroupMenu(menu);
        toast("无法显示群管菜单");
    }
}

// ==================== 生命周期 ====================
public void unLoadPlugin() {
    synchronized (moderationJobs) {
        pluginStopped = true;
        for (ModerationJob job : moderationJobs.values()) job.group.waitingModerationJobs.clear();
        moderationJobs.clear();
        moderationClock.shutdownNow();
    }
    closeGroupMenu(activeMenu);
    menuWorker.shutdownNow();
    synchronized (groupStates) { groupStates.clear(); }
}

{
    initMessagesConfig();
    addItem("群管菜单", "openGroupMenu");
    addMenuItem("管理此成员", "openMemberMenu", new int[0]);
    for (Object enabledGroup : readLines(getEnabledFile())) {
        String groupId = (String) enabledGroup;
        GroupState state = getGroupState(groupId);
        boolean unmuteOn = isEnabled(groupId, "unmutedelegate");
        boolean unbanOn = isEnabled(groupId, "unbandelegate");
        synchronized (state) {
            if (unmuteOn) {
                watchDelegateMutes(groupId, state);
                refreshMutedMembers(groupId, state, true);
            }
            if (unbanOn) {
                startDelegateBanScan(groupId, state);
            }
        }
        if (unbanOn) sweepDelegateBanList(groupId);
    }
}

/*
*  MIT License
*
*  Regent-DREX v1.2
*
*  Copyright (c) 2026 YiJieqwq异界
*
*  Permission is hereby granted, free of charge, to any person obtaining a copy
*  of this software and associated documentation files (the "Software"), to deal
*  in the Software without restriction, including without limitation the rights
*  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
*  copies of the Software, and to permit persons to whom the Software is
*  furnished to do so, subject to the following conditions:

*  The above copyright notice and this permission notice shall be included in all
*  copies or substantial portions of the Software.

*  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
*  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
*  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
*  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
*  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
*  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
*/
