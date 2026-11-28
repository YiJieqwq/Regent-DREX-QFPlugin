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
    if ("MEMBER".equals(hostRole)) return "宿主在本群没有管理权限";
    if (!"OWNER".equals(hostRole) && !"ADMIN".equals(hostRole)) return "无法确认宿主在本群的身份";
    String targetRole = getMemberRole(groupId, target);
    if ("MEMBER".equals(targetRole)) return null;
    if ("OWNER".equals(targetRole)) return target + " 是本群群主，受保护";
    if ("ADMIN".equals(targetRole)) return target + " 是本群管理员，受保护";
    return "无法确认成员 " + target + " 在本群的身份";
}

public void removeGroupMember(String groupId, String target, boolean blacklist) {
    String reason = removalBlockReason(groupId, target);
    if (reason != null) throw new IllegalStateException(reason);
    kickGroup(groupId, target, blacklist);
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
    File f = getAllianceFile();
    if (!containsLine(f, groupId)) appendLine(f, groupId);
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
                    GroupState state = getGroupState(groupId);
                    synchronized (state) {
                        if (pluginStopped || !isSessionEnabled(groupId) || !isAllianceGroup(groupId)
                                || isProtected(groupId, target, myUin) || !isFbanUser(target)) continue;
                        removeGroupMember(groupId, target, true);
                    }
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
    try {
        sendMsg(groupId, content, 2);
    } catch (Exception e) { log("sendFeedbackError: " + e); }
}

class CommandReply {
    long messageId;
    StringBuilder local;
}

public void sendReplyFeedback(String groupId, CommandReply reply, String content) {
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
    if (seconds < 60) return seconds + "秒";
    if (seconds < 3600) return (seconds / 60) + "分";
    if (seconds < 86400) return (seconds / 3600) + "小时";
    return (seconds / 86400) + "天";
}

// ==================== 指令参数解析 ====================
class CommandArgs {
    String command;
    String subCommand;
    String value;
    ArrayList targets = new ArrayList();
    String timeStr;
    int timeSeconds;
    String reason;
}

Pattern mentionMarkers = Pattern.compile("(?i)@|\\[atUin=\\d+\\]");

public String normalizeArguments(String text) {
    return text.replaceAll("[\\s\\p{Z}]+", " ").trim();
}

// atMap 的显示名可能有空格或重名。只有能定位到当前位置的艾特才可成为目标。
public String[] readMention(String rest, String word, String arguments, Map atMap, String orderedUin) {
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
        return new String[] {orderedUin, word};
    }
    return null;
}

public CommandArgs parseCommand(String text, List atList, Map atMap) {
    CommandArgs args = new CommandArgs();
    String[] head = text.split(" ", 2);
    String command = head[0].toLowerCase(Locale.ROOT);
    args.command = command;
    String rest = head.length == 2 ? head[1] : "";
    String[] first = rest.split(" ", 2);
    String sub = first[0].toLowerCase(Locale.ROOT);
    if (command.equals("/set") || command.equals("/admin") || command.equals("/alliance") || command.equals("/vote")
            || (command.equals("/mute") && (sub.equals("all") || sub.equals("list")))
            || (command.equals("/unmute") && sub.equals("all")) || (command.equals("/ban") && sub.equals("list"))) {
        args.subCommand = sub;
        rest = first.length == 2 ? first[1] : "";
    }
    if (command.equals("/set")) {
        args.value = rest;
        return args;
    }

    boolean singleTarget = command.equals("/fban") || command.equals("/unfban") || command.equals("/vote");
    String arguments = rest;
    Matcher mentions = mentionMarkers.matcher(arguments);
    int mentionCount = 0;
    while (mentions.find()) mentionCount++;
    boolean ordered = atList != null && mentionCount == atList.size();
    int mentionIndex = 0;
    while (!rest.isEmpty()) {
        String word = rest.split(" ", 2)[0];
        String uin = word;
        if (!word.matches("\\d{4,12}")) {
            String orderedUin = ordered && mentionIndex < mentionCount ? String.valueOf(atList.get(mentionIndex)) : null;
            String[] mention = readMention(rest, word, arguments, atMap, orderedUin);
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
    if (command.equals("/mute") || (command.equals("/vote") && "mute".equals(args.subCommand))) {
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
    String lastError;
    TimerTask check;
}

class GroupState {
    VoteSession vote;
    Map mutedUntil = new HashMap();  // UIN -> 到期毫秒时间戳，0 表示已收到解禁事件
    boolean muteListLoaded;
    Map pendingUnmutes = new HashMap();  // UIN -> 正在等待 QQ 确认的个人解禁
    Map unmuteRetryAfter = new HashMap();  // UIN -> 名单补查可再次提交请求的时间
    TimerTask delegateScan;
    long lastChatUnmuteScan;
}

Map groupStates = new HashMap();
Timer voteTimer = new Timer(true);
Timer unmuteTimer = new Timer("Regent-DREX-unmute", true);
Timer muteListTimer = new Timer("Regent-DREX-mute-list", true);
long delegateScanIntervalMs = 10000L;
long unmuteCooldownMs = 60000L;
volatile boolean pluginStopped = false;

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
    commandHandlers.put("/mute", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "禁言失败: 权限不足"); return;
            }
            
            // /mute all
            if ("all".equals(args.subCommand)) {
                try {
                    shutUpAll(groupId, true);
                    sendReplyFeedback(groupId, reply, "已提交开启全体禁言请求 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "全体禁言失败: " + e.getMessage());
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
                sendReplyFeedback(groupId, reply, "格式错误: /mute @用户 <时间> [理由]\n时间格式: 15s(秒) / 30m(分) / 2h(时) / 1d(天)");
                return;
            }
            
            if (args.timeSeconds > 2592000) {
                sendReplyFeedback(groupId, reply, "禁言失败: 时间不能超过30天"); return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, reply, "禁言失败: 不能禁言宿主");
                    else sendReplyFeedback(groupId, reply, "禁言失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, "禁言失败: 权限不足"); continue;
                }
                
                try {
                    shutUp(groupId, target, args.timeSeconds);
                    String fb = "禁言成功! 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ") 时长: " + args.timeStr;
                    if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
                    fb += " 执行人: [atUin="+ operatorUin + "]";
                    sendReplyFeedback(groupId, reply, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "禁言失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /unmute ==========
    commandHandlers.put("/unmute", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "解禁失败: 权限不足"); return;
            }
            
            // /unmute all
            if ("all".equals(args.subCommand)) {
                try {
                    shutUpAll(groupId, false);
                    sendReplyFeedback(groupId, reply, "已提交关闭全体禁言请求 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "全体解禁失败: " + e.getMessage());
                }
                return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /unmute @用户 或 /unmute all");
                return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                try {
                    shutUp(groupId, target, 0);
                    sendReplyFeedback(groupId, reply, "已解禁 " + getMemberDisplayName(groupId, target) + "(" + target + ") 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "解禁失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /kick ==========
    commandHandlers.put("/kick", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "踢出失败: 权限不足"); return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /kick @用户"); return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, reply, "踢出失败: 不能踢出宿主");
                    else sendReplyFeedback(groupId, reply, "踢出失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, "踢出失败: 权限不足"); continue;
                }
                
                try {
                    removeGroupMember(groupId, target, false);
                    String fb = "已踢出 " + getMemberDisplayName(groupId, target) + "(" + target + ")";
                    if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
                    fb += " 执行人:[atUin=" + operatorUin + "]";
                    sendReplyFeedback(groupId, reply, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "踢出失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /ban (踢黑) ==========
    commandHandlers.put("/ban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "踢黑失败: 权限不足"); return;
            }
            
            // /ban list
            if ("list".equals(args.subCommand)) {
                File f = getBanFile(groupId);
                ArrayList list = readLines(f);
                if (list.isEmpty()) {
                    sendReplyFeedback(groupId, reply, "本群黑名单为空"); return;
                }
                StringBuilder sb = new StringBuilder("本群黑名单(" + list.size() + "人):\n");
                for (int i = 0; i < list.size(); i++) {
                    String u = (String) list.get(i);
                    if (u == null) continue;
                    sb.append((i + 1) + ". " + getMemberDisplayName(groupId, u) + "(" + u + ")\n");
                }
                sendReplyFeedback(groupId, reply, sb.toString().trim());
                return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /ban @用户 或 /ban list"); return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, reply, "踢黑失败: 不能拉黑宿主");
                    else sendReplyFeedback(groupId, reply, "踢黑失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, reply, "踢黑失败: 权限不足"); continue;
                }
                
                try {
                    removeGroupMember(groupId, target, true);
                    appendLine(getBanFile(groupId), target);
                    String fb = "踢黑成功! 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ")";
                    if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
                    fb += " 执行人:[atUin=" + operatorUin + "]";
                    sendReplyFeedback(groupId, reply, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "踢黑失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /admin ==========
    commandHandlers.put("/admin", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, reply, "权限不足: 仅主人可管理代管"); return;
            }
            
            // /admin list
            if ("list".equals(args.subCommand)) {
                File f = getDelegateFile();
                ArrayList list = readLines(f);
                if (list.isEmpty()) {
                    sendReplyFeedback(groupId, reply, "当前没有代管"); return;
                }
                StringBuilder sb = new StringBuilder("代管列表(" + list.size() + "人):\n");
                for (int i = 0; i < list.size(); i++) {
                    String u = (String) list.get(i);
                    if (u == null) continue;
                    sb.append((i + 1) + ". " + getMemberDisplayName(groupId, u) + "(" + u + ")\n");
                }
                sendReplyFeedback(groupId, reply, sb.toString().trim());
                return;
            }
            
            // /admin clear
            if ("clear".equals(args.subCommand)) {
                overwriteLines(getDelegateFile(), new ArrayList());
                sendReplyFeedback(groupId, reply, "代管已全部清空 执行人: [atUin="+ operatorUin + "]");
                return;
            }
            
            // /admin add 或 /admin rm
            if (args.subCommand == null || (!"add".equals(args.subCommand) && !"rm".equals(args.subCommand))) {
                sendReplyFeedback(groupId, reply, "格式错误: /admin add|rm|list|clear @用户");
                return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /admin " + args.subCommand + " @用户");
                return;
            }
            
            File f = getDelegateFile();
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                if (isOwner(target)) {
                    sendReplyFeedback(groupId, reply, "不能操作宿主"); continue;
                }
                
                if ("add".equals(args.subCommand)) {
                    if (containsLine(f, target)) {
                        sendReplyFeedback(groupId, reply, getMemberDisplayName(groupId, target) + " 已经是代管了");
                    } else {
                        appendLine(f, target);
                        sendReplyFeedback(groupId, reply, "已添加代管: " + getMemberDisplayName(groupId, target) + "(" + target + ") 执行人: [atUin="+ operatorUin + "]");
                    }
                } else if ("rm".equals(args.subCommand)) {
                    if (containsLine(f, target)) {
                        removeLine(f, target);
                        sendReplyFeedback(groupId, reply, "已删除代管: " + getMemberDisplayName(groupId, target) + "(" + target + ") 执行人: [atUin="+ operatorUin + "]");
                    } else {
                        sendReplyFeedback(groupId, reply, getMemberDisplayName(groupId, target) + " 不是代管");
                    }
                }
            }
        }
    });
    
    // ========== /alliance ==========
    commandHandlers.put("/alliance", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, reply, "权限不足: 仅主人可管理联盟"); return;
            }
            
            if ("add".equals(args.subCommand)) {
                addAllianceGroup(groupId);
                sendReplyFeedback(groupId, reply, "已添加联盟群: " + groupId + " 执行人: [atUin="+ operatorUin + "]");
            } else if ("rm".equals(args.subCommand)) {
                removeAllianceGroup(groupId);
                sendReplyFeedback(groupId, reply, "已取消联盟群: " + groupId + " 执行人: [atUin="+ operatorUin + "]");
            } else {
                sendReplyFeedback(groupId, reply, "格式错误: /alliance add|rm");
            }
        }
    });
    
    // ========== /fban ==========
    commandHandlers.put("/fban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "联盟封禁失败: 权限不足"); return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /fban @用户 [理由]"); return;
            }
            
            String target = (String) args.targets.get(0);
            
            if (isProtected(groupId, target, operatorUin)) {
                if (isOwner(target)) sendReplyFeedback(groupId, reply, "联盟封禁失败: 不能封禁宿主");
                else sendReplyFeedback(groupId, reply, "联盟封禁失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                return;
            }
            if (!canOperate(groupId, operatorUin, target)) {
                sendReplyFeedback(groupId, reply, "联盟封禁失败: 权限不足"); return;
            }
            if (isFbanUser(target)) {
                sendReplyFeedback(groupId, reply, "该用户已被封禁，请勿再次封禁"); return;
            }
            
            // 踢出当前群
            try {
                removeGroupMember(groupId, target, true);
            } catch (Exception e) {
                sendReplyFeedback(groupId, reply, "联盟封禁失败: " + e.getMessage());
                return;
            }
            
            // 记录封禁
            addFbanUser(target, args.reason);
            
            applyAllianceBan(groupId, target);
            String fb = "联盟封禁 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ")";
            if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
            fb += " 执行人: [atUin=" + operatorUin + "]";
            sendReplyFeedback(groupId, reply, fb);
        }
    });
    
    // ========== /unfban ==========
    commandHandlers.put("/unfban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "解除封禁失败: 权限不足"); return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /unfban @用户 [原因]"); return;
            }
            
            String target = (String) args.targets.get(0);
            
            if (!isFbanUser(target)) {
                sendReplyFeedback(groupId, reply, "该用户未被联盟封禁"); return;
            }
            if (!canOperate(groupId, operatorUin, target)) {
                sendReplyFeedback(groupId, reply, "解除封禁失败: 权限不足"); return;
            }
            
            removeFbanUser(target);
            String fb = "解除联盟封禁 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ")";
            if (args.reason != null && !args.reason.isEmpty()) fb += " 原因: " + args.reason;
            fb += " 执行人: [atUin="+ operatorUin + "]";
            sendReplyFeedback(groupId, reply, fb);
        }
    });
    
    // ========== /set ==========
    commandHandlers.put("/set", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "权限不足"); return;
            }
            
            if (args.subCommand.isEmpty() || args.value.isEmpty()) {
                sendReplyFeedback(groupId, reply, "格式错误: /set <key> <value>\n支持的 key: mutetime(秒)");
                return;
            }
            
            String key = args.subCommand;
            String value = args.value;
            
            if ("mutetime".equals(key)) {
                try {
                    int seconds = Integer.parseInt(value);
                    if (seconds <= 0 || seconds > 2592000) {
                        sendReplyFeedback(groupId, reply, "时间需在 1~2592000 秒之间"); return;
                    }
                    setGlobalConfig("default_mute_time", String.valueOf(seconds));
                    sendReplyFeedback(groupId, reply, "默认禁言时间已设为 " + formatTime(seconds) + " 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, reply, "格式错误: /set mutetime <秒数>");
                }
            } else {
                sendReplyFeedback(groupId, reply, "未知配置: " + key);
            }
        }
    });
    
    // ========== /status ==========
    commandHandlers.put("/status", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "权限不足"); return;
            }
            
            String muteOnAt = isEnabled(groupId, "muteonat") ? "开" : "关";
            String autoBan = isEnabled(groupId, "autoban") ? "开" : "关";
            String selfTitle = isEnabled(groupId, "selftitle") ? "开" : "关";
            String unmuteDel = isEnabled(groupId, "unmutedelegate") ? "开" : "关";
            String voteOn = isEnabled(groupId, "vote") ? "开" : "关";
            String defaultMuteTime = getGlobalConfig("default_mute_time", "2592000");
            
            String fb = "群状态:\n" +
                "艾特禁言: " + muteOnAt + " (默认" + formatTime(Integer.parseInt(defaultMuteTime)) + ")\n" +
                "禁言期间退群拉黑: " + autoBan + "\n" +
                "自助头衔: " + selfTitle + "\n" +
                "自动解禁代管: " + unmuteDel + "\n" +
                "投票功能: " + voteOn + "\n" +
                "联盟群: " + (isAllianceGroup(groupId) ? "是" : "否");
            sendReplyFeedback(groupId, reply, fb);
        }
    });
    
    // ========== /on ==========
    commandHandlers.put("/on", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) return;
            if (isSessionEnabled(groupId)) {
                sendReplyFeedback(groupId, reply, "群管已启用，无需重复开启");
                return;
            }
            appendLine(getEnabledFile(), groupId);
            if (!isSessionEnabled(groupId)) {
                sendReplyFeedback(groupId, reply, "未能保存本群启用状态，请检查插件日志"); return;
            }
            refreshMutedMembers(groupId, getGroupState(groupId), isEnabled(groupId, "unmutedelegate"));
            sendReplyFeedback(groupId, reply, "群管已启用 执行人:[atUin=" + operatorUin + "]");
        }
    });

    // ========== /off ==========
    commandHandlers.put("/off", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            if (!isOwner(operatorUin)) return;
            if (!isSessionEnabled(groupId)) {
                sendReplyFeedback(groupId, reply, "群管未启用，无需重复禁用");
                return;
            }
            removeLine(getEnabledFile(), groupId);
            if (isSessionEnabled(groupId)) {
                sendReplyFeedback(groupId, reply, "未能保存本群停用状态，请检查插件日志"); return;
            }
            GroupState state = getGroupState(groupId);
            clearVote(state);
            cancelGroupUnmutes(state);
            state.mutedUntil.clear();
            state.muteListLoaded = false;
            sendReplyFeedback(groupId, reply, "群管已禁用 执行人:[atUin=" + operatorUin + "]");
        }
    });
    // ========== /vote ==========
    commandHandlers.put("/vote", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            handleVote(groupId, operatorUin, args, reply);
        }
    });

    // ========== /help ==========
    commandHandlers.put("/help", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
            boolean isOwnerOrDel = isOwnerOrDelegate(groupId, operatorUin);
            StringBuilder sb = new StringBuilder();
            sb.append("群管指令:\n");
            sb.append("/mute @用户 <时间> [理由] - 禁言\n");
            sb.append("/mute all - 全体禁言\n");
            sb.append("/mute list - 查看禁言列表\n");
            sb.append("/unmute @用户 - 解禁\n");
            sb.append("/unmute all - 全体解禁\n");
            sb.append("/kick @用户 - 踢出\n");
            sb.append("/ban @用户 - 踢黑\n");
            sb.append("/ban list - 查看黑名单\n");
            sb.append("/vote kick|ban|fban @用户 [理由] - 发起投票\n");
            sb.append("/vote mute @用户 <时间> [理由] - 发起禁言投票\n");
            sb.append("/vote cancel - 取消投票\n");
            sb.append("/vote status - 查看投票\n");
            sb.append("/vote set count|timeout <值> - 投票设置\n");
            sb.append("/yes - 投同意票\n");
            if (isOwnerOrDel) {
                sb.append("/admin add|rm @用户 - 管理代管\n");
                sb.append("/admin list - 查看代管\n");
                sb.append("/alliance add|rm - 管理联盟群\n");
                sb.append("/fban @用户 [理由] - 联盟封禁\n");
                sb.append("/unfban @用户 [原因] - 解除联盟封禁\n");
                sb.append("/toggle muteonat|autoban|selftitle|unmutedelegate on|off\n");
                sb.append("/toggle vote on|off - 本群投票，默认关闭，关闭时取消当前投票\n");
                sb.append("/set mutetime <秒> - 默认禁言时间\n");
                sb.append("/status - 查看状态\n");
            }
            sb.append("/on - 启用本群群管\n");
            sb.append("/off - 禁用本群群管\n");
            sb.append("/help - 显示此帮助\n\n");
            sb.append("时间格式: 15s(秒) / 30m(分) / 2h(时) / 1d(天)\n");
            sb.append("支持 @用户 或直接输入 UIN");
            sendReplyFeedback(groupId, reply, sb.toString());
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
    if ("ban".equals(type)) return "踢黑";
    if ("fban".equals(type)) return "联盟封禁";
    if ("mute".equals(type)) return "禁言";
    return "踢出";
}

// 以下投票状态的读写均持有对应群的 GroupState 锁。
public void clearVote(GroupState state) {
    if (state.vote != null) {
        state.vote.timeoutTask.cancel();
        state.vote = null;
        voteTimer.purge();
    }
}

public void expireVote(VoteSession expected) {
    if (pluginStopped) return;
    GroupState state = getGroupState(expected.groupId);
    synchronized (state) {
        if (pluginStopped || state.vote != expected) return;
        clearVote(state);
        if (isSessionEnabled(expected.groupId) && isEnabled(expected.groupId, "vote")) {
            sendFeedback(expected.groupId, "❌ 投票未通过 [" + expected.yesVoters.size() + "/" + expected.required
                + ", 已超时]\n目标: " + expected.targetName + "(" + expected.targetUin + ")");
        }
    }
}

public void handleVote(String groupId, String operatorUin, CommandArgs args, CommandReply reply) {
    GroupState state = getGroupState(groupId);
    VoteSession current = state.vote;
    if (current != null && System.currentTimeMillis() >= current.deadline) {
        expireVote(current);
        current = null;
    }
    String type = args.subCommand;
    if ("cancel".equals(type) || "status".equals(type)) {
        if (current == null) {
            sendReplyFeedback(groupId, reply, "当前没有进行中的投票"); return;
        }
        if ("cancel".equals(type)) {
            if (!operatorUin.equals(current.initiatorUin) && !isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, reply, "仅发起人或管理员可取消投票"); return;
            }
            clearVote(state);
            sendReplyFeedback(groupId, reply, "投票已取消 执行人:[atUin=" + operatorUin + "]");
        } else {
            long remaining = Math.max(0L, current.deadline - System.currentTimeMillis() + 999L) / 1000L;
            String fb = "[投票] " + voteTypeName(current.type) + "投票\n" +
                "发起人: [atUin=" + current.initiatorUin + "] (" + current.initiatorName + ")\n" +
                "目标: " + current.targetName + "(" + current.targetUin + ")\n" +
                "进度: [" + current.yesVoters.size() + "/" + current.required + "] " + formatYesVoters(current, groupId) +
                "\n剩余: " + remaining + "秒";
            sendReplyFeedback(groupId, reply, fb);
        }
        return;
    }

    if (!("kick".equals(type) || "ban".equals(type) || "fban".equals(type) || "mute".equals(type))
            || args.targets.isEmpty()) {
        sendReplyFeedback(groupId, reply, "格式错误: /vote kick|ban|fban @用户 [理由]\n/vote mute @用户 <时间> [理由]");
        return;
    }
    String target = (String) args.targets.get(0);
    if (isProtected(groupId, target, operatorUin)) {
        sendReplyFeedback(groupId, reply, "投票失败: 宿主和代管受保护"); return;
    }
    if ("mute".equals(type) && (args.timeSeconds <= 0 || args.timeSeconds > 2592000)) {
        sendReplyFeedback(groupId, reply, "格式错误: /vote mute @用户 <时间> [理由]，时长为 1 秒至 30 天");
        return;
    }
    if (current != null) {
        sendReplyFeedback(groupId, reply, "本群已有投票进行中，请先结束或取消当前投票"); return;
    }

    if (!"mute".equals(type)) {
        String reason = removalBlockReason(groupId, target);
        if (reason != null) {
            sendReplyFeedback(groupId, reply, "投票失败: " + reason);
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
    v.deadline = System.currentTimeMillis() + timeout * 1000L;
    v.timeoutTask = new TimerTask() {
        public void run() { expireVote(v); }
    };
    synchronized (voteTimer) {
        if (pluginStopped) return;
        voteTimer.schedule(v.timeoutTask, new Date(v.deadline));
        state.vote = v;
    }

    String fb = "[投票] [atUin=" + operatorUin + "] 发起" + voteTypeName(type) + "投票\n" +
        "目标: " + v.targetName + "(" + target + ")";
    if ("mute".equals(type)) fb += "  时长: " + v.timeStr;
    if (v.reason != null) fb += "\n理由: " + v.reason;
    fb += "\n回复 /yes 投票 (需" + v.required + "票, " + timeout + "秒)\n进度: [1/" + v.required + "] [atUin=" + operatorUin + "]";
    sendReplyFeedback(groupId, reply, fb);
}

public void handleVoteYes(String groupId, String senderUin) {
    GroupState state = getGroupState(groupId);
    VoteSession v = state.vote;
    if (v == null) return;
    if (System.currentTimeMillis() >= v.deadline) {
        expireVote(v);
        return;
    }
    if (senderUin.equals(v.targetUin) || !v.yesVoters.add(senderUin)) return;

    int current = v.yesVoters.size();
    if (current >= v.required) {
        clearVote(state);
        if (isProtected(groupId, v.targetUin, v.initiatorUin)) {
            sendFeedback(groupId, "投票已结束，目标目前受保护");
            return;
        }
        executeVoteAction(v, groupId);
    } else {
        sendFeedback(groupId, "[投票] 进度: [" + current + "/" + v.required + "] " + formatYesVoters(v, groupId));
    }
}

public void executeVoteAction(VoteSession v, String groupId) {
    String fb = "";
    try {
        if ("mute".equals(v.type)) {
            shutUp(groupId, v.targetUin, v.timeSeconds);
            fb = "禁言成功! 用户: " + v.targetName + "(" + v.targetUin + ") 时长: " + v.timeStr;
            if (v.reason != null && !v.reason.isEmpty()) fb += " 理由: " + v.reason;
        } else if ("kick".equals(v.type)) {
            removeGroupMember(groupId, v.targetUin, false);
            fb = "已踢出 " + v.targetName + "(" + v.targetUin + ")";
            if (v.reason != null && !v.reason.isEmpty()) fb += " 理由: " + v.reason;
        } else if ("ban".equals(v.type)) {
            removeGroupMember(groupId, v.targetUin, true);
            appendLine(getBanFile(groupId), v.targetUin);
            fb = "踢黑成功! 用户: " + v.targetName + "(" + v.targetUin + ")";
            if (v.reason != null && !v.reason.isEmpty()) fb += " 理由: " + v.reason;
        } else if ("fban".equals(v.type)) {
            removeGroupMember(groupId, v.targetUin, true);
            addFbanUser(v.targetUin, v.reason);
            
            applyAllianceBan(groupId, v.targetUin);
            fb = "联盟封禁 用户: " + v.targetName + "(" + v.targetUin + ")";
            if (v.reason != null && !v.reason.isEmpty()) fb += " 理由: " + v.reason;
        }
        fb += "\n投票结果: " + v.yesVoters.size() + "/" + v.required + " 通过";
        fb += "\n投票人: " + formatYesVoters(v, groupId);
        sendFeedback(groupId, "✅ 投票通过\n" + fb);
    } catch (Exception e) {
        sendFeedback(groupId, "投票执行失败: " + e.getMessage());
    }
}

// ==================== 显示禁言列表 ====================
public void showMuteList(String groupId, CommandReply reply) {
    try {
        List list = getProhibitList(groupId);
        if (list == null) {
            sendReplyFeedback(groupId, reply, "暂时无法读取本群禁言名单"); return;
        }
        if (list.isEmpty()) {
            sendReplyFeedback(groupId, reply, "当前没有人被禁言"); return;
        }
        
        StringBuilder sb = new StringBuilder("禁言列表(" + list.size() + "人):\n");
        ArrayList safeList = new ArrayList(list);
        for (int i = 0; i < safeList.size(); i++) {
            Object item = safeList.get(i);
            try {
                String uin = item.user;
                String name = item.userName;
                if (uin != null) {
                    sb.append((i + 1) + ". " + (name != null ? name : uin) + "(" + uin + ")\n");
                }
            } catch (Exception e) { }
        }
        sb.append("输入序号可快速操作: 解禁/踢/踢黑");
        sendReplyFeedback(groupId, reply, sb.toString().trim());
    } catch (Exception e) {
        sendReplyFeedback(groupId, reply, "获取禁言列表失败: " + e.getMessage());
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
    PendingUnmute pending = (PendingUnmute) group.pendingUnmutes.remove(userUin);
    if (pending != null && pending.check != null) pending.check.cancel();
    group.unmuteRetryAfter.remove(userUin);
}

public void cancelGroupUnmutes(GroupState group) {
    if (group.delegateScan != null) {
        group.delegateScan.cancel();
        group.delegateScan = null;
        muteListTimer.purge();
    }
    for (Object uin : new ArrayList(group.pendingUnmutes.keySet())) {
        cancelDelegateUnmute(group, (String) uin);
    }
    group.unmuteRetryAfter.clear();
    group.lastChatUnmuteScan = 0L;
    unmuteTimer.purge();
}

public void requestDelegateUnmute(PendingUnmute pending) {
    if (pluginStopped) return;
    pending.attempts++;
    try {
        shutUp(pending.groupId, pending.userUin, 0L);
    } catch (Exception e) {
        pending.lastError = e.toString();
    }
}

public void scheduleUnmuteCheck(GroupState group, PendingUnmute pending) {
    // shutUp 也可能在返回前就触发解禁回调。
    if (group.pendingUnmutes.get(pending.userUin) != pending) return;
    TimerTask job = new TimerTask() {
        public void run() {
            synchronized (group) {
                if (pluginStopped || group.pendingUnmutes.get(pending.userUin) != pending) return;
                try {
                    verifyDelegateUnmute(group, pending);
                } catch (Exception e) {
                    cancelDelegateUnmute(group, pending.userUin);
                    log("自动解禁核对异常 群=" + pending.groupId + " 成员=" + pending.userUin + " " + e);
                }
            }
        }
    };
    synchronized (unmuteTimer) {
        if (pluginStopped) return;
        pending.check = job;
        long delay = pending.previouslyAbsent ? 3000L : pending.attempts * 1000L;
        unmuteTimer.schedule(job, delay);
    }
}

public void verifyDelegateUnmute(GroupState group, PendingUnmute pending) {
    String groupId = pending.groupId;
    String uin = pending.userUin;
    if (!isSessionEnabled(groupId) || !isEnabled(groupId, "unmutedelegate") || !isDelegate(groupId, uin)) {
        cancelDelegateUnmute(group, uin);
        return;
    }
    Map active = readMutedMembers(groupId);
    if (pluginStopped || group.pendingUnmutes.get(uin) != pending) return;
    if (active != null && !active.containsKey(uin)) {
        // 名单可能晚于禁言事件更新，一次空结果不足以确认已经解禁。
        if (pending.previouslyAbsent || System.currentTimeMillis() >= pending.muteUntil) {
            cancelDelegateUnmute(group, uin);
            if (group.mutedUntil.containsKey(uin)) group.mutedUntil.put(uin, 0L);
            return;
        }
        pending.previouslyAbsent = true;
    } else {
        if (pending.attempts >= 3 || (active == null && System.currentTimeMillis() >= pending.muteUntil)) {
            cancelDelegateUnmute(group, uin);
            group.unmuteRetryAfter.put(uin, System.currentTimeMillis() + unmuteCooldownMs);
            String result = active == null ? "无法读取禁言名单" : "QQ 仍列为禁言";
            String detail = "自动解禁未确认 群=" + groupId + " 成员=" + uin + " 请求次数=" + pending.attempts + " " + result;
            try {
                Object hostMember = getMemberInfo(groupId, myUin);
                if (hostMember != null) detail += " 宿主群身份=" + hostMember.role;
            } catch (Exception ignored) { }
            if (pending.lastError != null) detail += " 接口异常=" + pending.lastError;
            log(detail);
            return;
        }
        pending.previouslyAbsent = false;
        requestDelegateUnmute(pending);
    }
    scheduleUnmuteCheck(group, pending);
}

public void startDelegateUnmute(GroupState group, String groupId, String uin, long muteUntil) {
    group.unmuteRetryAfter.remove(uin);
    PendingUnmute pending = (PendingUnmute) group.pendingUnmutes.get(uin);
    if (pending != null) {
        pending.muteUntil = muteUntil;
        pending.previouslyAbsent = false;
        return;
    }
    pending = new PendingUnmute();
    pending.groupId = groupId;
    pending.userUin = uin;
    pending.muteUntil = muteUntil;
    group.pendingUnmutes.put(uin, pending);
    requestDelegateUnmute(pending);
    scheduleUnmuteCheck(group, pending);
}

// 只为开启自动解禁的群挂一个补查任务。群聊空闲、未收到禁言回调时也能发现新禁言。
public void watchDelegateMutes(String groupId, GroupState group) {
    if (group.delegateScan != null) return;
    TimerTask scan = new TimerTask() {
        public void run() {
            synchronized (group) {
                try {
                    if (pluginStopped || group.delegateScan != this) return;
                    if (isSessionEnabled(groupId) && isEnabled(groupId, "unmutedelegate")) {
                        refreshMutedMembers(groupId, group, true);
                    }
                } catch (Exception e) { log("自动解禁补查异常 群=" + groupId + " " + e); }
            }
        }
    };
    synchronized (muteListTimer) {
        if (pluginStopped) return;
        group.delegateScan = scan;
        muteListTimer.schedule(scan, delegateScanIntervalMs, delegateScanIntervalMs);
    }
}

public void refreshMutedMembers(String groupId, GroupState state, boolean checkDelegates) {
    if (checkDelegates) watchDelegateMutes(groupId, state);
    boolean seedAutoban = !state.muteListLoaded && isEnabled(groupId, "autoban");
    if (!seedAutoban && !checkDelegates) return;
    Map active = readMutedMembers(groupId);
    if (active == null || pluginStopped) return;
    if (seedAutoban) {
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
            if (retryAfter != null) {
                if (now < retryAfter.longValue()) continue;
                if ("MEMBER".equals(getMemberRole(groupId, myUin))) {
                    state.unmuteRetryAfter.put(user, now + unmuteCooldownMs);
                    continue;
                }
            }
            startDelegateUnmute(state, groupId, (String) user, until.longValue());
        }
    }
}

public void joinGroup(String groupId, String userUin) {
    if (userUin == null || userUin.isEmpty() || "0".equals(userUin)) return;
    GroupState state = getGroupState(groupId);
    synchronized (state) {
        try {
            if (pluginStopped || !isSessionEnabled(groupId)) return;
            cancelDelegateUnmute(state, userUin);
            state.mutedUntil.remove(userUin);  // 新一次入群重新判断该成员的禁言状态
            if (isProtected(groupId, userUin, myUin)) return;
            boolean leaveBan = isEnabled(groupId, "autoban") && containsLine(getBanFile(groupId), userUin);
            if (leaveBan || (isAllianceGroup(groupId) && isFbanUser(userUin))) {
                removeGroupMember(groupId, userUin, true);
            }
        } catch (Exception e) { log("入群处理失败 群=" + groupId + " 成员=" + userUin + " " + e); }
    }
}

public void quitGroup(String groupId, String userUin) {
    if (userUin == null || userUin.isEmpty() || "0".equals(userUin)) return;
    GroupState state = getGroupState(groupId);
    synchronized (state) {
        try {
            cancelDelegateUnmute(state, userUin);
            if (pluginStopped || !isSessionEnabled(groupId) || !isEnabled(groupId, "autoban")) return;
            Long until = (Long) state.mutedUntil.get(userUin);
            if (isProtected(groupId, userUin, myUin)) return;
            if (until == null) {
                // 部分宿主在退群回调期间仍能查询到禁言，可补上尚未送达的禁言事件。
                Map current = readMutedMembers(groupId);
                if (current != null) until = (Long) current.get(userUin);
            }
            if (until == null || until.longValue() <= System.currentTimeMillis()) return;
            File bans = getBanFile(groupId);
            if (!containsLine(bans, userUin)) appendLine(bans, userUin);
        } catch (Exception e) { log("quitGroupError: " + e); }
    }
}

public void shutUpGroup(String groupId, String userUin, long seconds, String operatorUin) {
    if (userUin == null || userUin.isEmpty() || "0".equals(userUin)) return;
    GroupState state = getGroupState(groupId);
    synchronized (state) {
        try {
            if (pluginStopped || !isSessionEnabled(groupId)) return;
            if (seconds == 0) cancelDelegateUnmute(state, userUin);
            long until = seconds > 0 ? System.currentTimeMillis() + seconds * 1000L : 0L;
            if (isEnabled(groupId, "autoban")) {
                if (!state.muteListLoaded) refreshMutedMembers(groupId, state, false);
                state.mutedUntil.put(userUin, until);
            }
            if (seconds > 0 && isEnabled(groupId, "unmutedelegate") && isDelegate(groupId, userUin)) {
                startDelegateUnmute(state, groupId, userUin, until);
            }
        } catch (Exception e) { log("shutUpGroupError: " + e); }
    }
}

public void chatInterface(int type, String peerUin, String name) {
    GroupMenu open = activeMenu;
    if (open != null && (type != 2 || !open.groupId.equals(peerUin))) closeGroupMenu(open);
    if (type != 2 || peerUin == null || pluginStopped) return;
    GroupState group = getGroupState(peerUin);
    synchronized (group) {
        long now = System.currentTimeMillis();
        if (now - group.lastChatUnmuteScan < 30000L || !isSessionEnabled(peerUin)
                || !isEnabled(peerUin, "unmutedelegate") || pluginStopped) return;
        group.lastChatUnmuteScan = now;
        group.unmuteRetryAfter.clear();
        refreshMutedMembers(peerUin, group, true);
    }
}

// ==================== 主入口 ====================
public void onMsg(Object msg) {
    if (msg == null || msg.type != 2 || msg.msg == null) return;
    String senderUin = msg.userUin;
    String groupId = msg.peerUin;
    if (groupId == null || senderUin == null || senderUin.isEmpty() || "0".equals(senderUin) || "null".equals(senderUin)) return;

    GroupState state = getGroupState(groupId);
    synchronized (state) {
        if (!pluginStopped) handleGroupMessage(groupId, senderUin, msg);
    }
}

// 调用方持有本群的 GroupState 锁。聊天和本机菜单共用同一套指令和权限检查。
public void dispatchGroupCommand(String groupId, String senderUin, String text, List atList, Map atMap, CommandReply reply) {
    CommandArgs args = parseCommand(text, atList, atMap);
    if (!"/on".equals(args.command) && !"/off".equals(args.command) && !isSessionEnabled(groupId)) {
        if (reply.local != null) sendReplyFeedback(groupId, reply, "本群群管已停用");
        return;
    }
    if ("/toggle".equals(args.command)) {
        handleToggle(groupId, senderUin, text, reply);
        return;
    }
    boolean yes = text.equalsIgnoreCase("/yes");
    if (yes || "/vote".equals(args.command)) {
        if (!isEnabled(groupId, "vote")) {
            clearVote(getGroupState(groupId));
            if (!yes) sendReplyFeedback(groupId, reply, "本群投票已关闭，宿主或代管可用 /toggle vote on 开启");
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
    CommandHandler handler = (CommandHandler) commandHandlers.get(args.command);
    if (handler != null) handler.handle(groupId, senderUin, args, reply);
}

public void handleGroupMessage(String groupId, String senderUin, Object msg) {
    String trimmed = msg.msg.trim();
    if (trimmed.startsWith("/")) {
        CommandReply reply = new CommandReply();
        reply.messageId = msg.msgId;
        dispatchGroupCommand(groupId, senderUin, normalizeArguments(trimmed), msg.atList, msg.atMap, reply);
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
        sendReplyFeedback(groupId, reply, "权限不足"); return;
    }
    
    String[] parts = text.split("\\s+");
    if (parts.length < 4) {
        sendReplyFeedback(groupId, reply, "格式错误: /vote set count <数量> 或 /vote set timeout <秒>");
        return;
    }
    
    String key = parts[2].toLowerCase();
    String value = parts[3];
    
    if ("count".equals(key)) {
        try {
            int count = Integer.parseInt(value);
            if (count < 2 || count > 50) { sendReplyFeedback(groupId, reply, "票数需在 2~50 之间"); return; }
            setGlobalConfig("vote_count", String.valueOf(count));
            sendReplyFeedback(groupId, reply, "投票所需票数已设为 " + count + " 执行人:[atUin=" + operatorUin + "]");
        } catch (Exception e) {
            sendReplyFeedback(groupId, reply, "格式错误: /vote set count <数字>");
        }
    } else if ("timeout".equals(key)) {
        try {
            int timeout = Integer.parseInt(value);
            if (timeout < 10 || timeout > 3600) { sendReplyFeedback(groupId, reply, "超时需在 10~3600 秒之间"); return; }
            setGlobalConfig("vote_timeout", String.valueOf(timeout));
            sendReplyFeedback(groupId, reply, "投票超时已设为 " + timeout + "秒 执行人:[atUin=" + operatorUin + "]");
        } catch (Exception e) {
            sendReplyFeedback(groupId, reply, "格式错误: /vote set timeout <秒数>");
        }
    } else {
        sendReplyFeedback(groupId, reply, "未知配置: " + key + "\n可用: count timeout");
    }
}

String[] groupFeatureKeys = {"muteonat", "autoban", "selftitle", "unmutedelegate", "vote"};
String[] groupFeatureNames = {"艾特禁言", "禁言期间退群拉黑", "自助头衔", "自动解禁代管", "投票功能"};
String[] groupFeatureHints = {"成员 @ 宿主时自动禁言", "仅在成员个人禁言期间退群时生效", "成员发送「我要头衔…」设置头衔", "代管被禁言时自动尝试解禁", "关闭时会取消本群正在进行的投票"};

// ==================== /toggle 特殊处理（因为 atList 可能吃掉 feature 名） ====================
public void handleToggle(String groupId, String operatorUin, String text, CommandReply reply) {
    if (!isOwnerOrDelegate(groupId, operatorUin)) {
        sendReplyFeedback(groupId, reply, "权限不足"); return;
    }
    
    String features = "muteonat autoban selftitle unmutedelegate vote";
    String[] parts = text.split("\\s+");
    if (parts.length < 3) {
        sendReplyFeedback(groupId, reply, "格式错误: /toggle <功能名> on|off\n功能: " + features);
        return;
    }
    String feature = parts[1].toLowerCase(Locale.ROOT);
    String state = parts[2].toLowerCase(Locale.ROOT);
    if (!"on".equals(state) && !"off".equals(state)) {
        sendReplyFeedback(groupId, reply, "格式错误: /toggle " + feature + " on|off");
        return;
    }

    int featureIndex = Arrays.asList(groupFeatureKeys).indexOf(feature);
    if (featureIndex < 0) {
        sendReplyFeedback(groupId, reply, "未知功能: " + feature + "\n可用: " + features);
        return;
    }
    String nameZh = groupFeatureNames[featureIndex];
    boolean enabled = "on".equals(state);
    if (!setGroupConfig(groupId, feature, enabled ? "on" : null)) {
        sendReplyFeedback(groupId, reply, "未能保存本群设置，请检查插件日志");
        return;
    }
    GroupState group = getGroupState(groupId);
    String feedback = nameZh + (enabled ? "已开启" : "已关闭");
    if ("autoban".equals(feature)) {
        if (enabled) refreshMutedMembers(groupId, group, false);
        else {
            group.mutedUntil.clear();
            group.muteListLoaded = false;
        }
    } else if ("unmutedelegate".equals(feature)) {
        if (enabled) refreshMutedMembers(groupId, group, true);
        else cancelGroupUnmutes(group);
    } else if ("vote".equals(feature) && !enabled && group.vote != null) {
        clearVote(group);
        feedback += "，当前投票已取消";
    }
    sendReplyFeedback(groupId, reply, feedback + " 执行人: [atUin=" + operatorUin + "]");
}

// ==================== QFun 本机菜单 ====================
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
                    MenuPage page;
                    GroupState state = getGroupState(menu.groupId);
                    synchronized (state) {
                        if (pluginStopped || activeMenu != menu) return;
                        if (!hasMenuWindow(menu)) { closeGroupMenu(menu); return; }
                        page = buildMenuPage(menu, action);
                    }
                    menu.activity.runOnUiThread(new Runnable() {
                        public void run() { showMenuPage(menu, page, action.startsWith("/toggle ")); }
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
        if (action.startsWith("/toggle ") || "/on".equals(action) || "/off".equals(action)) {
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
        page.positiveAction = "/on";
    } else if ("home".equals(action)) {
        page.title = "群管菜单";
        page.status = "已启用";
        page.enabledFeatures = new HashSet();
        for (int i = 0; i < groupFeatureKeys.length; i++) {
            String key = groupFeatureKeys[i];
            page.choices.put(key, groupFeatureNames[i]);
            if (isEnabled(groupId, key)) page.enabledFeatures.add(key);
        }
        page.neutralLabel = "名单与投票";
        page.neutralAction = "lists";
        page.negativeLabel = "停用群管";
        page.back = "disable";
        page.positiveLabel = "完成";
    } else if ("lists".equals(action)) {
        page.title = "名单与投票";
        page.choices.put("/mute list", "禁言名单");
        page.choices.put("/ban list", "本群黑名单");
        page.choices.put("/admin list", "全局代管名单");
        page.choices.put("/vote status", "当前投票");
        page.negativeLabel = "返回";
        page.back = "home";
    } else if ("disable".equals(action)) {
        page.title = "停用本群群管";
        page.message = "停用后会取消本群正在进行的投票。";
        page.positiveLabel = "停用";
        page.positiveAction = "/off";
        page.negativeLabel = "返回";
        page.back = "home";
    } else if ("member".equals(action)) {
        String name = getMemberDisplayName(groupId, target);
        page.title = "管理 " + (target.equals(name) ? target : name + "（" + target + "）");
        page.choices.put("duration", "禁言…");
        page.choices.put("/unmute " + target, "解除禁言");
        page.choices.put("kick", "踢出本群…");
        page.choices.put("ban", "踢出并拉黑…");
    } else if ("duration".equals(action)) {
        page.title = "禁言时长 · " + target;
        String mute = "/mute " + target + " ";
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
        page.positiveAction = "/" + action + " " + target;
        page.negativeLabel = "返回";
        page.back = "member";
    }
    return page;
}

// 开关按点按顺序保存。导航和确认按钮只接受当前页的一次操作。
public boolean selectMenuAction(GroupMenu menu, MenuPage page, String action) {
    if (pluginStopped || menu != activeMenu || menu.page != page || menu.loading || !menu.dialog.isShowing()) return false;
    if (action != null && action.startsWith("/toggle ")) {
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
            if (!selectMenuAction(menu, page, "/toggle " + key + (checked ? " on" : " off"))) {
                button.setChecked(page.enabledFeatures.contains(key));
            }
        }
    });
    return sw;
}

public Object menuButton(Object ctx, GroupMenu menu, MenuPage page, String label, String action, boolean primary, MenuColors c) {
    boolean destructive = "/off".equals(action) || (action != null && (action.startsWith("/kick ") || action.startsWith("/ban ")));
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
                : menuSwitch(ctx, menu, page, key, label, groupFeatureHints[index], c);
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
    synchronized (voteTimer) {
        pluginStopped = true;
        voteTimer.cancel();
    }
    closeGroupMenu(activeMenu);
    menuWorker.shutdownNow();
    synchronized (muteListTimer) { muteListTimer.cancel(); }
    synchronized (unmuteTimer) { unmuteTimer.cancel(); }
    synchronized (groupStates) { groupStates.clear(); }
}

{
    addItem("群管菜单", "openGroupMenu");
    addMenuItem("管理此成员", "openMemberMenu", new int[0]);
    for (Object enabledGroup : readLines(getEnabledFile())) {
        String groupId = (String) enabledGroup;
        GroupState state = getGroupState(groupId);
        synchronized (state) {
            refreshMutedMembers(groupId, state, isEnabled(groupId, "unmutedelegate"));
        }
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
