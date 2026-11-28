// ==================== 简洁群管 — DREX 指令路由版 ====================
// 功能: /kick /ban /mute /unmute /admin /alliance /fban /unfban /toggle /set /status /help
// 存储: 文件系统（config/ 目录）
// 鉴权: 主人(owner) + 代管(delegate)

import java.io.*;
import java.util.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.regex.*;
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

public void sendReplyFeedback(String groupId, long replyMsgId, String content) {
    try {
        if (replyMsgId != 0) {
            sendReplyMsg(groupId, replyMsgId, content, 2);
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
    long lastChatUnmuteScan;
}

Map groupStates = new HashMap();
Timer voteTimer = new Timer(true);
Timer unmuteTimer = new Timer("Regent-DREX-unmute", true);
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
    void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId);
}

Map commandHandlers = new HashMap();

{
    // ========== /mute ==========
    commandHandlers.put("/mute", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "禁言失败: 权限不足"); return;
            }
            
            // /mute all
            if ("all".equals(args.subCommand)) {
                try {
                    shutUpAll(groupId, true);
                    sendReplyFeedback(groupId, replyMsgId, "已提交开启全体禁言请求 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "全体禁言失败: " + e.getMessage());
                }
                return;
            }
            
            // /mute list
            if ("list".equals(args.subCommand)) {
                showMuteList(groupId, replyMsgId);
                return;
            }
            
            // /mute @user <time> [reason]
            if (args.targets.isEmpty() || args.timeSeconds <= 0) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /mute @用户 <时间> [理由]\n时间格式: 15s(秒) / 30m(分) / 2h(时) / 1d(天)");
                return;
            }
            
            if (args.timeSeconds > 2592000) {
                sendReplyFeedback(groupId, replyMsgId, "禁言失败: 时间不能超过30天"); return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, replyMsgId, "禁言失败: 不能禁言宿主");
                    else sendReplyFeedback(groupId, replyMsgId, "禁言失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, replyMsgId, "禁言失败: 权限不足"); continue;
                }
                
                try {
                    shutUp(groupId, target, args.timeSeconds);
                    String fb = "禁言成功! 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ") 时长: " + args.timeStr;
                    if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
                    fb += " 执行人: [atUin="+ operatorUin + "]";
                    sendReplyFeedback(groupId, replyMsgId, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "禁言失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /unmute ==========
    commandHandlers.put("/unmute", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "解禁失败: 权限不足"); return;
            }
            
            // /unmute all
            if ("all".equals(args.subCommand)) {
                try {
                    shutUpAll(groupId, false);
                    sendReplyFeedback(groupId, replyMsgId, "已提交关闭全体禁言请求 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "全体解禁失败: " + e.getMessage());
                }
                return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /unmute @用户 或 /unmute all");
                return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                try {
                    shutUp(groupId, target, 0);
                    sendReplyFeedback(groupId, replyMsgId, "已解禁 " + getMemberDisplayName(groupId, target) + "(" + target + ") 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "解禁失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /kick ==========
    commandHandlers.put("/kick", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "踢出失败: 权限不足"); return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /kick @用户"); return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, replyMsgId, "踢出失败: 不能踢出宿主");
                    else sendReplyFeedback(groupId, replyMsgId, "踢出失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, replyMsgId, "踢出失败: 权限不足"); continue;
                }
                
                try {
                    removeGroupMember(groupId, target, false);
                    String fb = "已踢出 " + getMemberDisplayName(groupId, target) + "(" + target + ")";
                    if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
                    fb += " 执行人:[atUin=" + operatorUin + "]";
                    sendReplyFeedback(groupId, replyMsgId, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "踢出失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /ban (踢黑) ==========
    commandHandlers.put("/ban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "踢黑失败: 权限不足"); return;
            }
            
            // /ban list
            if ("list".equals(args.subCommand)) {
                File f = getBanFile(groupId);
                ArrayList list = readLines(f);
                if (list.isEmpty()) {
                    sendReplyFeedback(groupId, replyMsgId, "本群黑名单为空"); return;
                }
                StringBuilder sb = new StringBuilder("本群黑名单(" + list.size() + "人):\n");
                for (int i = 0; i < list.size(); i++) {
                    String u = (String) list.get(i);
                    if (u == null) continue;
                    sb.append((i + 1) + ". " + getMemberDisplayName(groupId, u) + "(" + u + ")\n");
                }
                sendReplyFeedback(groupId, replyMsgId, sb.toString().trim());
                return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /ban @用户 或 /ban list"); return;
            }
            
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                
                if (isProtected(groupId, target, operatorUin)) {
                    if (isOwner(target)) sendReplyFeedback(groupId, replyMsgId, "踢黑失败: 不能拉黑宿主");
                    else sendReplyFeedback(groupId, replyMsgId, "踢黑失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                    continue;
                }
                if (!canOperate(groupId, operatorUin, target)) {
                    sendReplyFeedback(groupId, replyMsgId, "踢黑失败: 权限不足"); continue;
                }
                
                try {
                    removeGroupMember(groupId, target, true);
                    appendLine(getBanFile(groupId), target);
                    String fb = "踢黑成功! 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ")";
                    if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
                    fb += " 执行人:[atUin=" + operatorUin + "]";
                    sendReplyFeedback(groupId, replyMsgId, fb);
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "踢黑失败: " + e.getMessage());
                }
            }
        }
    });
    
    // ========== /admin ==========
    commandHandlers.put("/admin", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "权限不足: 仅主人可管理代管"); return;
            }
            
            // /admin list
            if ("list".equals(args.subCommand)) {
                File f = getDelegateFile();
                ArrayList list = readLines(f);
                if (list.isEmpty()) {
                    sendReplyFeedback(groupId, replyMsgId, "当前没有代管"); return;
                }
                StringBuilder sb = new StringBuilder("代管列表(" + list.size() + "人):\n");
                for (int i = 0; i < list.size(); i++) {
                    String u = (String) list.get(i);
                    if (u == null) continue;
                    sb.append((i + 1) + ". " + getMemberDisplayName(groupId, u) + "(" + u + ")\n");
                }
                sendReplyFeedback(groupId, replyMsgId, sb.toString().trim());
                return;
            }
            
            // /admin clear
            if ("clear".equals(args.subCommand)) {
                overwriteLines(getDelegateFile(), new ArrayList());
                sendReplyFeedback(groupId, replyMsgId, "代管已全部清空 执行人: [atUin="+ operatorUin + "]");
                return;
            }
            
            // /admin add 或 /admin rm
            if (args.subCommand == null || (!"add".equals(args.subCommand) && !"rm".equals(args.subCommand))) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /admin add|rm|list|clear @用户");
                return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /admin " + args.subCommand + " @用户");
                return;
            }
            
            File f = getDelegateFile();
            for (Object targetObj : args.targets) {
                String target = (String) targetObj;
                if (isOwner(target)) {
                    sendReplyFeedback(groupId, replyMsgId, "不能操作宿主"); continue;
                }
                
                if ("add".equals(args.subCommand)) {
                    if (containsLine(f, target)) {
                        sendReplyFeedback(groupId, replyMsgId, getMemberDisplayName(groupId, target) + " 已经是代管了");
                    } else {
                        appendLine(f, target);
                        sendReplyFeedback(groupId, replyMsgId, "已添加代管: " + getMemberDisplayName(groupId, target) + "(" + target + ") 执行人: [atUin="+ operatorUin + "]");
                    }
                } else if ("rm".equals(args.subCommand)) {
                    if (containsLine(f, target)) {
                        removeLine(f, target);
                        sendReplyFeedback(groupId, replyMsgId, "已删除代管: " + getMemberDisplayName(groupId, target) + "(" + target + ") 执行人: [atUin="+ operatorUin + "]");
                    } else {
                        sendReplyFeedback(groupId, replyMsgId, getMemberDisplayName(groupId, target) + " 不是代管");
                    }
                }
            }
        }
    });
    
    // ========== /alliance ==========
    commandHandlers.put("/alliance", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwner(operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "权限不足: 仅主人可管理联盟"); return;
            }
            
            if ("add".equals(args.subCommand)) {
                addAllianceGroup(groupId);
                sendReplyFeedback(groupId, replyMsgId, "已添加联盟群: " + groupId + " 执行人: [atUin="+ operatorUin + "]");
            } else if ("rm".equals(args.subCommand)) {
                removeAllianceGroup(groupId);
                sendReplyFeedback(groupId, replyMsgId, "已取消联盟群: " + groupId + " 执行人: [atUin="+ operatorUin + "]");
            } else {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /alliance add|rm");
            }
        }
    });
    
    // ========== /fban ==========
    commandHandlers.put("/fban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "联盟封禁失败: 权限不足"); return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /fban @用户 [理由]"); return;
            }
            
            String target = (String) args.targets.get(0);
            
            if (isProtected(groupId, target, operatorUin)) {
                if (isOwner(target)) sendReplyFeedback(groupId, replyMsgId, "联盟封禁失败: 不能封禁宿主");
                else sendReplyFeedback(groupId, replyMsgId, "联盟封禁失败: " + getMemberDisplayName(groupId, target) + " 是代管，受保护");
                return;
            }
            if (!canOperate(groupId, operatorUin, target)) {
                sendReplyFeedback(groupId, replyMsgId, "联盟封禁失败: 权限不足"); return;
            }
            if (isFbanUser(target)) {
                sendReplyFeedback(groupId, replyMsgId, "该用户已被封禁，请勿再次封禁"); return;
            }
            
            // 踢出当前群
            try {
                removeGroupMember(groupId, target, true);
            } catch (Exception e) {
                sendReplyFeedback(groupId, replyMsgId, "联盟封禁失败: " + e.getMessage());
                return;
            }
            
            // 记录封禁
            addFbanUser(target, args.reason);
            
            applyAllianceBan(groupId, target);
            String fb = "联盟封禁 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ")";
            if (args.reason != null && !args.reason.isEmpty()) fb += " 理由: " + args.reason;
            fb += " 执行人: [atUin=" + operatorUin + "]";
            sendReplyFeedback(groupId, replyMsgId, fb);
        }
    });
    
    // ========== /unfban ==========
    commandHandlers.put("/unfban", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "解除封禁失败: 权限不足"); return;
            }
            
            if (args.targets.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /unfban @用户 [原因]"); return;
            }
            
            String target = (String) args.targets.get(0);
            
            if (!isFbanUser(target)) {
                sendReplyFeedback(groupId, replyMsgId, "该用户未被联盟封禁"); return;
            }
            if (!canOperate(groupId, operatorUin, target)) {
                sendReplyFeedback(groupId, replyMsgId, "解除封禁失败: 权限不足"); return;
            }
            
            removeFbanUser(target);
            String fb = "解除联盟封禁 用户: " + getMemberDisplayName(groupId, target) + "(" + target + ")";
            if (args.reason != null && !args.reason.isEmpty()) fb += " 原因: " + args.reason;
            fb += " 执行人: [atUin="+ operatorUin + "]";
            sendReplyFeedback(groupId, replyMsgId, fb);
        }
    });
    
    // ========== /set ==========
    commandHandlers.put("/set", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "权限不足"); return;
            }
            
            if (args.subCommand.isEmpty() || args.value.isEmpty()) {
                sendReplyFeedback(groupId, replyMsgId, "格式错误: /set <key> <value>\n支持的 key: mutetime(秒)");
                return;
            }
            
            String key = args.subCommand;
            String value = args.value;
            
            if ("mutetime".equals(key)) {
                try {
                    int seconds = Integer.parseInt(value);
                    if (seconds <= 0 || seconds > 2592000) {
                        sendReplyFeedback(groupId, replyMsgId, "时间需在 1~2592000 秒之间"); return;
                    }
                    setGlobalConfig("default_mute_time", String.valueOf(seconds));
                    sendReplyFeedback(groupId, replyMsgId, "默认禁言时间已设为 " + formatTime(seconds) + " 执行人: [atUin="+ operatorUin + "]");
                } catch (Exception e) {
                    sendReplyFeedback(groupId, replyMsgId, "格式错误: /set mutetime <秒数>");
                }
            } else {
                sendReplyFeedback(groupId, replyMsgId, "未知配置: " + key);
            }
        }
    });
    
    // ========== /status ==========
    commandHandlers.put("/status", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "权限不足"); return;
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
            sendReplyFeedback(groupId, replyMsgId, fb);
        }
    });
    
    // ========== /on ==========
    commandHandlers.put("/on", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwner(operatorUin)) return;
            if (isSessionEnabled(groupId)) {
                sendReplyFeedback(groupId, replyMsgId, "群管已启用，无需重复开启");
                return;
            }
            appendLine(getEnabledFile(), groupId);
            refreshMutedMembers(groupId, getGroupState(groupId), isEnabled(groupId, "unmutedelegate"));
            sendReplyFeedback(groupId, replyMsgId, "群管已启用 执行人:[atUin=" + operatorUin + "]");
        }
    });

    // ========== /off ==========
    commandHandlers.put("/off", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            if (!isOwner(operatorUin)) return;
            if (!isSessionEnabled(groupId)) {
                sendReplyFeedback(groupId, replyMsgId, "群管未启用，无需重复禁用");
                return;
            }
            removeLine(getEnabledFile(), groupId);
            GroupState state = getGroupState(groupId);
            clearVote(state);
            cancelGroupUnmutes(state);
            state.mutedUntil.clear();
            state.muteListLoaded = false;
            sendReplyFeedback(groupId, replyMsgId, "群管已禁用 执行人:[atUin=" + operatorUin + "]");
        }
    });
    // ========== /vote ==========
    commandHandlers.put("/vote", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
            handleVote(groupId, operatorUin, args, replyMsgId);
        }
    });

    // ========== /help ==========
    commandHandlers.put("/help", new CommandHandler() {
        public void handle(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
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
            sendReplyFeedback(groupId, replyMsgId, sb.toString());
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

public void handleVote(String groupId, String operatorUin, CommandArgs args, long replyMsgId) {
    GroupState state = getGroupState(groupId);
    VoteSession current = state.vote;
    if (current != null && System.currentTimeMillis() >= current.deadline) {
        expireVote(current);
        current = null;
    }
    String type = args.subCommand;
    if ("cancel".equals(type) || "status".equals(type)) {
        if (current == null) {
            sendReplyFeedback(groupId, replyMsgId, "当前没有进行中的投票"); return;
        }
        if ("cancel".equals(type)) {
            if (!operatorUin.equals(current.initiatorUin) && !isOwnerOrDelegate(groupId, operatorUin)) {
                sendReplyFeedback(groupId, replyMsgId, "仅发起人或管理员可取消投票"); return;
            }
            clearVote(state);
            sendReplyFeedback(groupId, replyMsgId, "投票已取消 执行人:[atUin=" + operatorUin + "]");
        } else {
            long remaining = Math.max(0L, current.deadline - System.currentTimeMillis() + 999L) / 1000L;
            String fb = "[投票] " + voteTypeName(current.type) + "投票\n" +
                "发起人: [atUin=" + current.initiatorUin + "] (" + current.initiatorName + ")\n" +
                "目标: " + current.targetName + "(" + current.targetUin + ")\n" +
                "进度: [" + current.yesVoters.size() + "/" + current.required + "] " + formatYesVoters(current, groupId) +
                "\n剩余: " + remaining + "秒";
            sendReplyFeedback(groupId, replyMsgId, fb);
        }
        return;
    }

    if (!("kick".equals(type) || "ban".equals(type) || "fban".equals(type) || "mute".equals(type))
            || args.targets.isEmpty()) {
        sendReplyFeedback(groupId, replyMsgId, "格式错误: /vote kick|ban|fban @用户 [理由]\n/vote mute @用户 <时间> [理由]");
        return;
    }
    String target = (String) args.targets.get(0);
    if (isProtected(groupId, target, operatorUin)) {
        sendReplyFeedback(groupId, replyMsgId, "投票失败: 宿主和代管受保护"); return;
    }
    if ("mute".equals(type) && (args.timeSeconds <= 0 || args.timeSeconds > 2592000)) {
        sendReplyFeedback(groupId, replyMsgId, "格式错误: /vote mute @用户 <时间> [理由]，时长为 1 秒至 30 天");
        return;
    }
    if (current != null) {
        sendReplyFeedback(groupId, replyMsgId, "本群已有投票进行中，请先结束或取消当前投票"); return;
    }

    if (!"mute".equals(type)) {
        String reason = removalBlockReason(groupId, target);
        if (reason != null) {
            sendReplyFeedback(groupId, replyMsgId, "投票失败: " + reason);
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
    sendReplyFeedback(groupId, replyMsgId, fb);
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
public void showMuteList(String groupId, long replyMsgId) {
    try {
        List list = getProhibitList(groupId);
        if (list == null || list.isEmpty()) {
            sendReplyFeedback(groupId, replyMsgId, "当前没有人被禁言"); return;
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
        sendReplyFeedback(groupId, replyMsgId, sb.toString().trim());
    } catch (Exception e) {
        sendReplyFeedback(groupId, replyMsgId, "获取禁言列表失败: " + e.getMessage());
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
            if (uin != null && remaining > 0) active.put(uin, now + remaining * 1000L);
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
}

public void cancelGroupUnmutes(GroupState group) {
    for (Object uin : new ArrayList(group.pendingUnmutes.keySet())) {
        cancelDelegateUnmute(group, (String) uin);
    }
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

public void refreshMutedMembers(String groupId, GroupState state, boolean checkDelegates) {
    boolean seedAutoban = !state.muteListLoaded && isEnabled(groupId, "autoban");
    if (!seedAutoban && !checkDelegates) return;
    Map active = readMutedMembers(groupId);
    if (active == null) return;
    if (seedAutoban) {
        Map known = new HashMap(active);
        known.putAll(state.mutedUntil);  // 名单读取重试时优先采用已收到的事件，包括解禁
        state.mutedUntil = known;
        state.muteListLoaded = true;
    }
    if (checkDelegates) {
        Set delegates = new HashSet(readLines(getDelegateFile()));
        delegates.add(myUin);
        for (Object user : delegates) {
            Long until = (Long) active.get(user);
            if (until != null) startDelegateUnmute(state, groupId, (String) user, until.longValue());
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
    if (type != 2 || peerUin == null || pluginStopped) return;
    GroupState group = getGroupState(peerUin);
    synchronized (group) {
        long now = System.currentTimeMillis();
        if (now - group.lastChatUnmuteScan < 30000L || !isSessionEnabled(peerUin)
                || !isEnabled(peerUin, "unmutedelegate") || pluginStopped) return;
        group.lastChatUnmuteScan = now;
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

public void handleGroupMessage(String groupId, String senderUin, Object msg) {
    String trimmed = msg.msg.trim();
    long replyMsgId = msg.msgId;
    if (trimmed.startsWith("/")) {
        String text = normalizeArguments(trimmed);
        CommandArgs args = parseCommand(text, msg.atList, msg.atMap);
        if (!"/on".equals(args.command) && !"/off".equals(args.command) && !isSessionEnabled(groupId)) return;
        if ("/toggle".equals(args.command)) {
            handleToggle(groupId, senderUin, text, replyMsgId);
            return;
        }
        boolean yes = text.equalsIgnoreCase("/yes");
        if (yes || "/vote".equals(args.command)) {
            if (!isEnabled(groupId, "vote")) {
                clearVote(getGroupState(groupId));
                if (!yes) sendReplyFeedback(groupId, replyMsgId, "本群投票已关闭，宿主或代管可用 /toggle vote on 开启");
                return;
            }
            if (yes) {
                handleVoteYes(groupId, senderUin);
                return;
            }
            if ("set".equals(args.subCommand)) {
                handleVoteSet(groupId, senderUin, text, replyMsgId);
                return;
            }
        }
        CommandHandler handler = (CommandHandler) commandHandlers.get(args.command);
        if (handler != null) handler.handle(groupId, senderUin, args, replyMsgId);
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

public void handleVoteSet(String groupId, String operatorUin, String text, long replyMsgId) {
    if (!isOwnerOrDelegate(groupId, operatorUin)) {
        sendReplyFeedback(groupId, replyMsgId, "权限不足"); return;
    }
    
    String[] parts = text.split("\\s+");
    if (parts.length < 4) {
        sendReplyFeedback(groupId, replyMsgId, "格式错误: /vote set count <数量> 或 /vote set timeout <秒>");
        return;
    }
    
    String key = parts[2].toLowerCase();
    String value = parts[3];
    
    if ("count".equals(key)) {
        try {
            int count = Integer.parseInt(value);
            if (count < 2 || count > 50) { sendReplyFeedback(groupId, replyMsgId, "票数需在 2~50 之间"); return; }
            setGlobalConfig("vote_count", String.valueOf(count));
            sendReplyFeedback(groupId, replyMsgId, "投票所需票数已设为 " + count + " 执行人:[atUin=" + operatorUin + "]");
        } catch (Exception e) {
            sendReplyFeedback(groupId, replyMsgId, "格式错误: /vote set count <数字>");
        }
    } else if ("timeout".equals(key)) {
        try {
            int timeout = Integer.parseInt(value);
            if (timeout < 10 || timeout > 3600) { sendReplyFeedback(groupId, replyMsgId, "超时需在 10~3600 秒之间"); return; }
            setGlobalConfig("vote_timeout", String.valueOf(timeout));
            sendReplyFeedback(groupId, replyMsgId, "投票超时已设为 " + timeout + "秒 执行人:[atUin=" + operatorUin + "]");
        } catch (Exception e) {
            sendReplyFeedback(groupId, replyMsgId, "格式错误: /vote set timeout <秒数>");
        }
    } else {
        sendReplyFeedback(groupId, replyMsgId, "未知配置: " + key + "\n可用: count timeout");
    }
}

// ==================== /toggle 特殊处理（因为 atList 可能吃掉 feature 名） ====================
public void handleToggle(String groupId, String operatorUin, String text, long replyMsgId) {
    if (!isOwnerOrDelegate(groupId, operatorUin)) {
        sendReplyFeedback(groupId, replyMsgId, "权限不足"); return;
    }
    
    String features = "muteonat autoban selftitle unmutedelegate vote";
    String[] parts = text.split("\\s+");
    if (parts.length < 3) {
        sendReplyFeedback(groupId, replyMsgId, "格式错误: /toggle <功能名> on|off\n功能: " + features);
        return;
    }
    String feature = parts[1].toLowerCase(Locale.ROOT);
    String state = parts[2].toLowerCase(Locale.ROOT);
    if (!"on".equals(state) && !"off".equals(state)) {
        sendReplyFeedback(groupId, replyMsgId, "格式错误: /toggle " + feature + " on|off");
        return;
    }

    String nameZh;
    if ("muteonat".equals(feature)) nameZh = "艾特禁言";
    else if ("autoban".equals(feature)) nameZh = "禁言期间退群拉黑";
    else if ("selftitle".equals(feature)) nameZh = "自助头衔";
    else if ("unmutedelegate".equals(feature)) nameZh = "自动解禁代管";
    else if ("vote".equals(feature)) nameZh = "投票功能";
    else {
        sendReplyFeedback(groupId, replyMsgId, "未知功能: " + feature + "\n可用: " + features);
        return;
    }

    boolean enabled = "on".equals(state);
    if (!setGroupConfig(groupId, feature, enabled ? "on" : null)) {
        sendReplyFeedback(groupId, replyMsgId, "未能保存本群设置，请检查插件日志");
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
    sendReplyFeedback(groupId, replyMsgId, feedback + " 执行人: [atUin=" + operatorUin + "]");
}

// ==================== 生命周期 ====================
public void unLoadPlugin() {
    synchronized (voteTimer) {
        pluginStopped = true;
        voteTimer.cancel();
    }
    synchronized (unmuteTimer) { unmuteTimer.cancel(); }
    synchronized (groupStates) { groupStates.clear(); }
}

{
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
